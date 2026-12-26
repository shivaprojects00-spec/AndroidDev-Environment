# FIXER backend MVP

FastAPI service for FIXER accounts and one-to-one messaging.

## Implemented API

- `GET /health` — API process health.
- `POST /auth/register` — case-insensitive unique username, password, one-time recovery key.
- `POST /auth/login` — bearer access token.
- `POST /auth/recover` — password reset using recovery key.
- `GET /users/search?q=...` — authenticated username search.
- `POST /conversations` — create or reuse a one-to-one conversation.
- `GET /conversations` — list conversations.
- `POST /conversations/{id}/messages` — persist message with client-generated idempotency ID.
- `GET /conversations/{id}/messages` — private message history.
- `POST/DELETE /users/{id}/block` — block/unblock.
- `POST /users/{id}/report` — submit report.

## Local setup

```bash
python -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

API docs: `http://127.0.0.1:8000/docs`.

Default database is SQLite at `backend/fixer.db`. Set `DATABASE_URL` for PostgreSQL and a strong random `FIXER_JWT_SECRET` before deployment. The built-in development secret must never be used in production.

## Tests

```bash
python -m pytest -q
```

## Release limitations

- Android app is not connected to this API yet.
- Real-time WebSocket fan-out, delivered/read receipts, durable Android outbox, end-to-end encryption, rate limiting, account deletion and reviewed database migrations remain to be implemented and tested.
- Startup creates tables for MVP convenience; production must use versioned migrations and a backup/restore drill.
- Recovery keys are returned once and stored only as Argon2 hashes.
- Automatic SMS fallback is not promised; Android SMS sending is restricted and depends on cellular service and policy compliance.
