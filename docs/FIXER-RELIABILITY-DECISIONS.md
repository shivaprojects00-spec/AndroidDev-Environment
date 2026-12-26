# FIXER reliability decisions

Status: initial engineering baseline, 2026-12-26.

## Product decisions already agreed

- App name: FIXER.
- Open messaging: any registered user can start a conversation with another registered user.
- Usernames must be unique without case sensitivity.
- Account identity uses an immutable internal user ID; the username is a public lookup name, not the database identity.
- The initial account plan is username + password + generated recovery key, with no compulsory Google, email, or phone login.
- Offline nearby communication is an experimental capability; internet messaging remains the eventual long-distance fallback.

## No-loss message delivery contract

A message must not disappear just because connectivity changes. The implementation must follow these rules:

1. Create the message locally with a stable client-generated ID and keep it in a durable local outbox.
2. Show `Queued` until the server confirms a durable database commit.
3. Retry safely after reconnecting. The server must enforce uniqueness on the message ID within the sender/account scope, so retrying is idempotent.
4. Only show `Sent` after the server's transaction commits.
5. Only show `Delivered` after the recipient device acknowledges receipt; only show `Read` after the recipient opens the conversation and acknowledges it.
6. Never delete the local outbox copy merely because a request timed out. Reconcile by message ID after reconnecting.
7. For nearby/offline relays, keep end-to-end encrypted payloads, expiry, replay protection, duplicate suppression, and explicit relay consent. Do not relay plaintext private messages.

## SMS fallback decision

A regular third-party messaging app cannot assume it may silently send SMS. Google Play restricts SMS permissions, generally requiring the app to be the active default SMS handler or qualify for a specific exception. An SMS Intent requires the user to complete the send action. Therefore:

- No `SEND_SMS`, `READ_SMS`, or `RECEIVE_SMS` permission is added to FIXER at this stage.
- No automatic SMS notification is promised or treated as guaranteed delivery.
- Phone number collection is not required for the first account version.
- Any later SMS experiment must pass Android-version tests, user-consent review, and the applicable distribution-policy review before being enabled.

## Implementation order

1. Backend process health + CI test baseline.
2. Database choice, schema, migrations, and persistence tests.
3. Account creation, secure password hashing, recovery-key handling, and session design.
4. Conversation membership and message persistence with idempotency.
5. Client outbox and reconnect reconciliation.
6. Real-time delivery and delivery acknowledgements.
7. Nearby transport experiments and device capability checks.
8. Block/report controls, rate limits, privacy controls, and security tests.

## Release gate

Do not create or distribute a new APK until the affected source compiles, automated tests pass, and the app is tested on the target Android phone. A successful API health check alone is not proof that messaging or offline delivery works.
