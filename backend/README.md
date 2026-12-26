# FIXER backend

This folder contains the first backend foundation for FIXER.

## Current scope

- FastAPI application entry point: `app.main:app`
- Process health endpoint: `GET /health`
- Automated health endpoint test

The health endpoint reports only that the API process is responding. It does **not** claim that a database, account system, or messaging service is ready.

## Run locally

```bash
python -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

Open `http://127.0.0.1:8000/health` to check the endpoint.

## Run tests

From this directory:

```bash
python -m pip install -r requirements.txt
python -m pytest -q
```

## Safety and reliability rules for the next phases

1. Never acknowledge a message as durably sent until the database transaction commits.
2. Keep a client-side outbox so temporary network loss does not erase unsent messages.
3. Give each client-created message a stable idempotency ID so retries cannot create duplicate messages.
4. Use explicit delivery states; a queued message is not the same as a delivered or read message.
5. Add database migrations and automated tests before introducing persistent user or message data.
6. Do not silently send SMS from the app. Android SMS permissions are restricted; any future SMS flow must be policy-compliant, transparent, user-consented, and separately tested. SMS is not a core delivery dependency.
7. Do not add paid SMS, paid push, or paid storage dependencies to the free-first baseline.

No account or messaging endpoints are implemented yet. This is deliberate: persistence, authentication, authorization, and retry semantics must be designed and tested before exposing them.
