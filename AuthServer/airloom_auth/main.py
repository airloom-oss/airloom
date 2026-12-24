from __future__ import annotations

import os
import re
import threading
import time
from collections import defaultdict, deque
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import Depends, FastAPI, HTTPException, Request, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, Field

from airloom_auth.store import AuthStore, AuthUser, DuplicateAccountError

EMAIL_PATTERN = re.compile(r"^[^@\s]{1,64}@[^@\s]{1,255}\.[^@\s]{2,}$")
USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9_-]{2,32}$")
RATE_LIMIT_WINDOW_SECONDS = 300
MAX_AUTH_ATTEMPTS = 10
security = HTTPBearer(auto_error=False)


class RegisterRequest(BaseModel):
    email: str = Field(min_length=3, max_length=254)
    username: str = Field(min_length=2, max_length=32)
    password: str = Field(min_length=8, max_length=1024)
    accepted_eula: bool


class LoginRequest(BaseModel):
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=1, max_length=1024)


class AuthResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    user: dict[str, str]


class AccessCodeResponse(BaseModel):
    access_code: str


def create_app(store: AuthStore | None = None) -> FastAPI:
    database_path = Path(os.environ.get("AIRLOOM_AUTH_DATABASE", "data/airloom-auth.sqlite3"))
    auth_store = store or AuthStore(database_path)
    failed_attempts: dict[str, deque[float]] = defaultdict(deque)
    limiter_lock = threading.Lock()

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        auth_store.initialize()
        yield

    app = FastAPI(title="Airloom Auth API", version="0.1.0", lifespan=lifespan)
    app.state.auth_store = auth_store
    app.state.failed_attempts = failed_attempts
    origins = [
        origin.strip()
        for origin in os.environ.get(
            "AIRLOOM_AUTH_CORS_ORIGINS",
            "https://airloom.github.io,http://localhost:8000,http://127.0.0.1:8000",
        ).split(",")
        if origin.strip()
    ]
    app.add_middleware(
        CORSMiddleware,
        allow_origins=origins,
        allow_credentials=False,
        allow_methods=["GET", "POST"],
        allow_headers=["Authorization", "Content-Type"],
    )

    def current_user(
        credentials: HTTPAuthorizationCredentials | None = Depends(security),
    ) -> AuthUser:
        if credentials is None or credentials.scheme.lower() != "bearer":
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Authentication required")
        user = auth_store.get_user_for_token(credentials.credentials)
        if user is None:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or expired session")
        return user

    def check_attempt_limit(request: Request) -> str:
        client = request.client
        client_id = client.host if client is not None else "unknown"
        now = time.monotonic()
        with limiter_lock:
            attempts = failed_attempts[client_id]
            while attempts and now - attempts[0] > RATE_LIMIT_WINDOW_SECONDS:
                attempts.popleft()
            if len(attempts) >= MAX_AUTH_ATTEMPTS:
                raise HTTPException(
                    status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                    detail="Too many authentication attempts; try again later",
                )
        return client_id

    def record_attempt(client_id: str) -> None:
        with limiter_lock:
            failed_attempts[client_id].append(time.monotonic())
            if len(failed_attempts) > 10_000:
                expired_before = time.monotonic() - RATE_LIMIT_WINDOW_SECONDS
                for address in tuple(failed_attempts):
                    bucket = failed_attempts[address]
                    while bucket and bucket[0] < expired_before:
                        bucket.popleft()
                    if not bucket:
                        failed_attempts.pop(address, None)

    @app.get("/healthz")
    def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.post("/api/v1/auth/register", response_model=AuthResponse, status_code=status.HTTP_201_CREATED)
    def register(body: RegisterRequest, request: Request) -> AuthResponse:
        client_id = check_attempt_limit(request)
        email = body.email.strip().casefold()
        username = body.username.strip()
        if not EMAIL_PATTERN.fullmatch(email):
            raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_ENTITY, detail="Enter a valid email address")
        if not USERNAME_PATTERN.fullmatch(username):
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Username must be 2–32 letters, digits, underscores, or hyphens",
            )
        if not body.accepted_eula:
            raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_ENTITY, detail="EULA acceptance is required")
        try:
            user, token = auth_store.register(email, username, body.password)
        except DuplicateAccountError:
            record_attempt(client_id)
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Email or username is already registered")
        record_attempt(client_id)
        return AuthResponse(access_token=token, user=user.public_data())

    @app.post("/api/v1/auth/login", response_model=AuthResponse)
    def login(body: LoginRequest, request: Request) -> AuthResponse:
        client_id = check_attempt_limit(request)
        authenticated = auth_store.authenticate(body.email, body.password)
        if authenticated is None:
            record_attempt(client_id)
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid email or password")
        user, token = authenticated
        with limiter_lock:
            failed_attempts.pop(client_id, None)
        return AuthResponse(access_token=token, user=user.public_data())

    @app.get("/api/v1/auth/me")
    def me(user: AuthUser = Depends(current_user)) -> dict[str, dict[str, str]]:
        return {"user": user.public_data()}

    @app.post("/api/v1/auth/access-code/regenerate", response_model=AccessCodeResponse)
    def regenerate_access_code(
        user: AuthUser = Depends(current_user),
    ) -> AccessCodeResponse:
        try:
            code = auth_store.regenerate_access_code(user.user_id)
        except LookupError:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Account no longer exists")
        return AccessCodeResponse(access_code=code)

    @app.post("/api/v1/auth/logout", status_code=status.HTTP_204_NO_CONTENT)
    def logout(
        credentials: HTTPAuthorizationCredentials | None = Depends(security),
    ) -> None:
        if credentials is not None and credentials.scheme.lower() == "bearer":
            auth_store.revoke_token(credentials.credentials)

    return app


app = create_app()


def run() -> None:
    import uvicorn

    uvicorn.run(
        "airloom_auth.main:app",
        host=os.environ.get("AIRLOOM_AUTH_HOST", "127.0.0.1"),
        port=int(os.environ.get("AIRLOOM_AUTH_PORT", "8000")),
        reload=False,
    )


if __name__ == "__main__":
    run()
