from __future__ import annotations

import sqlite3
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Iterator

from airloom_auth.security import (
    _DUMMY_PASSWORD_HASH,
    _DUMMY_SALT,
    hash_password,
    hash_session_token,
    new_access_code,
    new_session_token,
    verify_password,
)

SESSION_LIFETIME = timedelta(days=30)


@dataclass(frozen=True)
class AuthUser:
    user_id: int
    email: str
    username: str
    access_code: str
    created_at: str

    def public_data(self) -> dict[str, str]:
        return {
            "email": self.email,
            "username": self.username,
            "access_code": self.access_code,
            "created_at": self.created_at,
        }


class DuplicateAccountError(Exception):
    pass


class AuthStore:
    def __init__(self, database_path: str | Path) -> None:
        self.database_path = Path(database_path)

    def initialize(self) -> None:
        self.database_path.parent.mkdir(parents=True, exist_ok=True)
        with self._connect() as connection:
            connection.executescript(
                """
                CREATE TABLE IF NOT EXISTS users (
                    id INTEGER PRIMARY KEY,
                    email TEXT NOT NULL UNIQUE,
                    username TEXT NOT NULL,
                    username_normalized TEXT NOT NULL UNIQUE,
                    password_salt BLOB NOT NULL,
                    password_hash BLOB NOT NULL,
                    access_code TEXT NOT NULL UNIQUE,
                    created_at TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS sessions (
                    token_hash BLOB PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    expires_at TEXT NOT NULL,
                    created_at TEXT NOT NULL
                );
                CREATE INDEX IF NOT EXISTS sessions_user_id ON sessions(user_id);
                """
            )

    def register(self, email: str, username: str, password: str) -> tuple[AuthUser, str]:
        canonical_email = email.strip().casefold()
        clean_username = username.strip()
        salt, password_hash = hash_password(password)
        now = _now()
        for _attempt in range(16):
            code = new_access_code()
            token = new_session_token()
            try:
                with self._connect() as connection:
                    cursor = connection.execute(
                        """
                        INSERT INTO users
                            (email, username, username_normalized, password_salt, password_hash, access_code, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        (
                            canonical_email,
                            clean_username,
                            clean_username.casefold(),
                            salt,
                            password_hash,
                            code,
                            now,
                        ),
                    )
                    user_id = int(cursor.lastrowid)
                    self._create_session(connection, user_id, token, now)
                    user = AuthUser(user_id, canonical_email, clean_username, code, now)
                    return user, token
            except sqlite3.IntegrityError as error:
                if self._account_exists(canonical_email, clean_username.casefold()):
                    raise DuplicateAccountError from error
        raise RuntimeError("Unable to allocate a unique access code; retry the request")

    def authenticate(self, email: str, password: str) -> tuple[AuthUser, str] | None:
        canonical_email = email.strip().casefold()
        with self._connect() as connection:
            row = connection.execute(
                """
                SELECT id, email, username, password_salt, password_hash, access_code, created_at
                FROM users WHERE email = ?
                """,
                (canonical_email,),
            ).fetchone()
            if row is None:
                verify_password(password, _DUMMY_SALT, _DUMMY_PASSWORD_HASH)
                return None
            if not verify_password(password, bytes(row["password_salt"]), bytes(row["password_hash"])):
                return None
            user = _user_from_row(row)
            token = new_session_token()
            self._create_session(connection, user.user_id, token, _now())
            return user, token

    def get_user_for_token(self, token: str) -> AuthUser | None:
        now = _now()
        token_hash = hash_session_token(token)
        with self._connect() as connection:
            row = connection.execute(
                """
                SELECT u.id, u.email, u.username, u.access_code, u.created_at
                FROM sessions s JOIN users u ON u.id = s.user_id
                WHERE s.token_hash = ? AND s.expires_at > ?
                """,
                (token_hash, now),
            ).fetchone()
            return _user_from_row(row) if row is not None else None

    def regenerate_access_code(self, user_id: int) -> str:
        for _attempt in range(16):
            code = new_access_code()
            try:
                with self._connect() as connection:
                    cursor = connection.execute(
                        "UPDATE users SET access_code = ? WHERE id = ?",
                        (code, user_id),
                    )
                    if cursor.rowcount != 1:
                        raise LookupError("account no longer exists")
                    return code
            except sqlite3.IntegrityError:
                continue
        raise RuntimeError("Unable to allocate a unique access code; retry the request")

    def revoke_token(self, token: str) -> None:
        with self._connect() as connection:
            connection.execute("DELETE FROM sessions WHERE token_hash = ?", (hash_session_token(token),))

    def _create_session(
        self,
        connection: sqlite3.Connection,
        user_id: int,
        token: str,
        created_at: str,
    ) -> None:
        expires_at = (datetime.now(timezone.utc) + SESSION_LIFETIME).isoformat()
        connection.execute(
            "INSERT INTO sessions (token_hash, user_id, expires_at, created_at) VALUES (?, ?, ?, ?)",
            (hash_session_token(token), user_id, expires_at, created_at),
        )

    def _account_exists(self, email: str, username_normalized: str) -> bool:
        with self._connect() as connection:
            return connection.execute(
                "SELECT 1 FROM users WHERE email = ? OR username_normalized = ?",
                (email, username_normalized),
            ).fetchone() is not None

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        connection = sqlite3.connect(self.database_path, timeout=5)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA foreign_keys = ON")
        connection.execute("PRAGMA busy_timeout = 5000")
        try:
            with connection:
                yield connection
        finally:
            connection.close()


def _now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _user_from_row(row: sqlite3.Row) -> AuthUser:
    return AuthUser(
        user_id=int(row["id"]),
        email=str(row["email"]),
        username=str(row["username"]),
        access_code=str(row["access_code"]),
        created_at=str(row["created_at"]),
    )
