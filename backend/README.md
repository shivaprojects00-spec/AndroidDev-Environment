# FIXER backend MVP

FastAPI service for FIXER accounts and one-to-one messaging.

## Implemented API

- `GET /health` — API and database readiness check.
- `WS /ws` — authenticated live event stream (send the bearer token in the Authorization header).
- `POST /auth/challenge/register` and `POST /auth/password-challenge` — short-lived challenges bound to the account and P-256 device public key.
- `POST /auth/register-account` — create an account with unique username, phone number, email and password; passwords are Argon2-hashed.
- `POST /auth/password-login` — sign in using phone, email or username plus password; a successful password proof registers the current device.
- `PUT /auth/account` — add/update phone, email and password for an existing authenticated device account.
- `POST /auth/forgot-password` — reset password using the recovery key; old device sessions are revoked and a rotated key is returned inside this recovery flow.
- `POST /auth/register-device` and `/auth/login-device` — legacy registered-device migration sign-in using an Android Keystore signature.
- `POST /auth/recover-device` — rotate the device credential using the one-time recovery key; all previously registered devices and their sessions are revoked.
- `PUT/DELETE /devices/push-token` — register or clear the current device's FCM token.
- Legacy password routes remain disabled; current account/password endpoints use the signed device challenge flow.
- `GET /users/search?q=...` — authenticated username search.
- `POST /conversations` — create or reuse a one-to-one conversation.
- `GET /conversations` — list conversations.
- `POST /conversations/{id}/messages` — persist message with client-generated idempotency ID.
- `GET /conversations/{id}/messages` — private message history.
- `POST/DELETE /users/{id}/block` — block/unblock.
- `GET /users/blocks` — list the signed-in user's blocked accounts.
- `POST /users/{id}/report` — submit report.
- `POST /messages/{id}/delivered` and `/read` — idempotent delivery/read receipts.
- `PATCH/DELETE /messages/{id}` and `POST/DELETE /messages/{id}/reactions` — message controls exposed by the API.

## Local setup

```bash
python -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements-dev.txt
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

On Termux, run `bash start-termux.sh` from the backend directory. API docs: `http://127.0.0.1:8000/docs`. For local Android testing on the same phone, use `http://127.0.0.1:8000` or `http://localhost:8000` in the app; the Android client permits cleartext HTTP only for loopback hosts. Remote deployments must use HTTPS.

The primary metadata database is configured with `DATABASE_URL`. Local/Termux setup defaults to SQLite. Hosted deployments use PostgreSQL and `requirements-postgres.txt`.

### Non-replicating message storage

Message bodies and reactions live in dedicated PostgreSQL shards; account/device/conversation metadata stays in the primary database. A conversation is assigned to exactly one shard and never moves automatically. Message rows are not copied between providers. Each message ID carries its shard prefix, so receipts, edits, deletes and reactions route directly to the correct database.

Configure `FIXER_MESSAGE_SHARDS` as a JSON object mapping stable shard IDs to PostgreSQL URLs, for example:

```json
{"s0":"postgresql://...","s1":"postgresql://..."}
```

Keep existing shard IDs and URLs stable. Add new IDs (`s2`, `s3`, etc.) only when adding capacity; do not rename or reorder existing IDs. New conversations are distributed with rendezvous hashing. The allocator probes candidate shards one at a time and stops assigning new conversations to a shard when its database reaches 85% of `FIXER_MESSAGE_SHARD_LIMIT_BYTES` (default 900,000,000 bytes), preserving headroom. Existing-message writes are paused at 95% of that configured limit so the provider hard cap is not reached unexpectedly. Existing conversations remain pinned to their original shard. If that shard is unavailable, message operations return a retryable 503; the Android encrypted outbox retries when service returns. This is not replica failover: no duplicate live message copies are maintained, so permanent loss of a shard can lose its unique message data.

Neon Free currently provides 1 GB per project and up to 20 GB across projects; each project has its own compute and network quotas. A practical layout is Prisma Postgres (up to 2 GB) for metadata plus multiple Neon projects for message shards, up to the account's aggregate free storage cap. The total is not a single pooled database and each shard is a separate failure domain. See the provider plans before provisioning: https://neon.com/docs/introduction/plans and https://www.prisma.io/postgres/free-postgresql-hosting.

### Rolling retention

Every message receives a fixed `expires_at` timestamp 20 days after creation. The API process runs a bounded-batch cleanup worker every 15 minutes while it is awake and immediately after startup. Expired messages and their reactions are deleted; expired/consumed authentication challenges are also removed. The Android encrypted offline outbox applies the same 20-day expiry when it is next opened or retried. When the free API sleeps due to inactivity, server cleanup runs on its next wake before the service resumes normal use. Expired messages are therefore not intended to remain accessible while waiting for physical cleanup. Provider point-in-time recovery may retain recent change history for a short recovery window; it is not a second application-level message copy.

Set a strong random `FIXER_JWT_SECRET` before deployment. The built-in development secret must never be used in production.

## Tests

```bash
python -m pip install -r requirements-dev.txt
python -m pytest -q
```

## Release limitations

- Android account screens support username + phone + email + password registration, and phone/email/username + password login. Existing device accounts can migrate via registered-device sign-in or their saved recovery key, then add phone/email/password in settings. The private signing key remains in Android Keystore.
- Recovery key entry is confined to Forgot Password. A one-time key is issued at account creation and rotated after password reset; it must be saved safely. Password reset revokes old device sessions.
- The Android client opens an authenticated WebSocket and reconnects after a dropped connection.
- The Android app stores outgoing messages in an encrypted local outbox and retries them when network connectivity returns. A remote message cannot travel between distant users while there is no internet or physical relay path.
- WebSocket fan-out currently runs in one API process; multi-instance deployments need shared pub/sub.
- Background notifications use Firebase Cloud Messaging when a Firebase project and service-account credentials are configured. Set `FIXER_FIREBASE_PROJECT_ID` and `FIXER_FIREBASE_SERVICE_ACCOUNT_JSON` on the backend; pass `FIXER_FIREBASE_API_KEY`, `FIXER_FIREBASE_APP_ID`, `FIXER_FIREBASE_PROJECT_ID`, and `FIXER_FIREBASE_SENDER_ID` as build environment variables for Android. These Firebase credentials are not committed to this repository. Without configuration, foreground WebSocket and outbox behavior still work, but push is unavailable.
- FCM requires Google Play services and internet access on the recipient device. It cannot wake a device with no network connection; a queued message is delivered after connectivity returns.
- End-to-end encryption, account deletion, shared pub/sub for multiple API instances, and a full versioned migration framework remain to be implemented and tested.
- Startup creates tables for MVP convenience; production must use versioned migrations and a backup/restore drill.
- Recovery keys are returned once and stored only as Argon2 hashes. Device public keys are stored with SHA-256 fingerprints; private signing keys remain in Android Keystore.
- Phone/email OTP verification is not active because no SMS/email verification provider is configured. Password sign-in challenge failures have a per-account cap; shared multi-instance throttling for every sensitive endpoint still needs implementation.
- Biometric/device-credential unlock is enabled on Android 11+ devices that report an enrolled strong biometric or device credential. On older Android versions or unsupported devices the app currently falls back to normal session access.
- No SMS fallback or guaranteed background push notification is implemented. Messages queued on a sender's phone are uploaded when that phone reconnects; recipient delivery requires a reachable server and then the recipient app to reconnect unless push notifications are added.
