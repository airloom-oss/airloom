import tempfile
import sqlite3
import unittest
from pathlib import Path

from fastapi.testclient import TestClient

from airloom_auth.main import create_app
from airloom_auth.store import AuthStore


class AuthApiTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.database_path = Path(self.temp_dir.name) / "auth.sqlite3"
        self.client = TestClient(create_app(AuthStore(self.database_path)))
        self.client.__enter__()

    def tearDown(self):
        self.client.__exit__(None, None, None)
        self.temp_dir.cleanup()

    def register(self, email="dev@example.com", username="airloom_dev", password="correct horse battery"):
        return self.client.post(
            "/api/v1/auth/register",
            json={
                "email": email,
                "username": username,
                "password": password,
                "accepted_eula": True,
            },
        )

    def test_registration_login_and_logout(self):
        created = self.register()
        self.assertEqual(created.status_code, 201)
        account = created.json()
        self.assertEqual(len(account["user"]["access_code"]), 6)
        self.assertEqual(account["user"]["access_code"], account["user"]["access_code"].upper())

        headers = {"Authorization": f"Bearer {account['access_token']}"}
        self.assertEqual(self.client.get("/api/v1/auth/me", headers=headers).status_code, 200)

        signed_in = self.client.post(
            "/api/v1/auth/login",
            json={"email": "DEV@example.com", "password": "correct horse battery"},
        )
        self.assertEqual(signed_in.status_code, 200)
        self.assertNotEqual(signed_in.json()["access_token"], account["access_token"])

        logged_out = self.client.post("/api/v1/auth/logout", headers=headers)
        self.assertEqual(logged_out.status_code, 204)
        self.assertEqual(self.client.get("/api/v1/auth/me", headers=headers).status_code, 401)

    def test_duplicate_accounts_bad_password_and_eula(self):
        self.assertEqual(self.register().status_code, 201)
        self.assertEqual(self.register(email="DEV@example.com").status_code, 409)
        wrong_password = self.client.post(
            "/api/v1/auth/login",
            json={"email": "dev@example.com", "password": "incorrect password"},
        )
        self.assertEqual(wrong_password.status_code, 401)
        no_eula = self.client.post(
            "/api/v1/auth/register",
            json={
                "email": "other@example.com",
                "username": "other_user",
                "password": "correct horse battery",
                "accepted_eula": False,
            },
        )
        self.assertEqual(no_eula.status_code, 422)

    def test_password_and_session_tokens_are_not_stored_in_plaintext(self):
        response = self.register(password="very secret phrase")
        self.assertEqual(response.status_code, 201)
        token = response.json()["access_token"]
        with sqlite3.connect(self.database_path) as connection:
            salt, password_hash, token_hash = connection.execute(
                """
                SELECT u.password_salt, u.password_hash, s.token_hash
                FROM users u JOIN sessions s ON s.user_id = u.id
                """
            ).fetchone()
        self.assertEqual(len(salt), 16)
        self.assertEqual(len(password_hash), 64)
        self.assertNotEqual(password_hash, b"very secret phrase")
        self.assertEqual(len(token_hash), 32)
        self.assertNotEqual(token_hash, token.encode("ascii"))

    def test_access_code_rotation_requires_authentication(self):
        self.assertEqual(
            self.client.post("/api/v1/auth/access-code/regenerate").status_code,
            401,
        )
        created = self.register().json()
        headers = {"Authorization": f"Bearer {created['access_token']}"}
        rotated = self.client.post("/api/v1/auth/access-code/regenerate", headers=headers)
        self.assertEqual(rotated.status_code, 200)
        self.assertNotEqual(rotated.json()["access_code"], created["user"]["access_code"])

    def test_login_attempts_are_rate_limited(self):
        for _ in range(10):
            response = self.client.post(
                "/api/v1/auth/login",
                json={"email": "missing@example.com", "password": "incorrect password"},
            )
            self.assertEqual(response.status_code, 401)
        limited = self.client.post(
            "/api/v1/auth/login",
            json={"email": "missing@example.com", "password": "incorrect password"},
        )
        self.assertEqual(limited.status_code, 429)


if __name__ == "__main__":
    unittest.main()
