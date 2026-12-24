# Airloom AuthServer

FastAPI service for browser account registration, sign-in, and offline access-code
management. Passwords are stored as per-account scrypt hashes (`N=16384`, `r=8`,
`p=1`, 64-byte output, 16-byte random salt). API session tokens are random opaque
values; only SHA-256 token digests are persisted. Access codes are six random
characters from the same unambiguous alphabet used by Android.

Run locally with Python 3.11 or newer:

```sh
python -m venv .venv
. .venv/bin/activate
python -m pip install -e '.[test]'
airloom-auth-server
```

By default the API listens on `127.0.0.1:8000` and creates
`data/airloom-auth.sqlite3`. Configure `AIRLOOM_AUTH_DATABASE`,
`AIRLOOM_AUTH_HOST`, `AIRLOOM_AUTH_PORT`, and comma-separated
`AIRLOOM_AUTH_CORS_ORIGINS` for a deployment. Serve it behind HTTPS and configure
the static site's `<meta name="airloom-auth-api">` value or
`window.AIRLOOM_AUTH_API_BASE` to the deployed `/api/v1` endpoint. For local
development, serve `docs/` from a local web server and use
`http://127.0.0.1:8000/api/v1` as the API base, with that page origin included in
`AIRLOOM_AUTH_CORS_ORIGINS`. Do not expose the development server directly to the
internet.

Endpoints: `POST /api/v1/auth/register`, `POST /api/v1/auth/login`,
`GET /api/v1/auth/me`, `POST /api/v1/auth/access-code/regenerate`,
`POST /api/v1/auth/logout`, and `GET /healthz`.
