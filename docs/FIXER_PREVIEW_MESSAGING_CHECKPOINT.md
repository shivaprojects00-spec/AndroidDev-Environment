# FIXER Preview — Server Messaging Foundation

## Isolation
- Changes are limited to `preview-web/`, `backend/app/main.py`, and `backend/tests/test_api.py` on `preview/fixer-isolated-foundation`.
- Preview uses its own Render API service and Neon branch/database.
- Production API, production database, Android source and APK workflows are untouched.

## Messaging capabilities connected
- Authenticated username directory search.
- Server-backed 1-to-1 conversation creation and inbox/archive lists.
- Persistent server message history with cursor pagination (`before_id`).
- Unread counts from persisted message read state.
- Idempotent message send using a stable client-generated message ID; retry reuses the same ID.
- Server-backed edit, delete, reactions, delivered/read acknowledgements and archive/restore.
- Authenticated WebSocket events with explicit preview-origin validation.
- Browser WebSocket auth uses a negotiated `fixer.v1` subprotocol; bearer token is not placed in the URL.
- Typing start/stop events are authorized against conversation membership.
- Eight-second HTTP reconciliation remains as a reconnect / slow-network fallback.
- Read receipts can be hidden from the sender while the recipient's own unread state still advances.

## Reliability and security choices
- Message history is the durable source of truth; WebSocket is the low-latency event path.
- Client message IDs make retries safe against duplicate insertion.
- History cursors use the ordered `(created_at, id)` pair to avoid timestamp-tie gaps.
- WebSocket frames are size-limited; unsupported or unauthorized events are rejected.
- WebSocket origin is restricted to the isolated preview website; native clients without a browser Origin header continue to use Authorization headers.
- Message history is returned newest-page-first with a stable older-page cursor.
- Message retention remains the configured 20-day policy.

## Automated checks added
- Inbox unread counts, archive state and reaction history.
- Stable cursor pagination across messages sharing a timestamp.
- Unread count after read receipts are disabled.
- Browser WebSocket subprotocol authentication and typing events.

## Explicit remaining scope
- Current conversation creation remains direct-message only; group conversations need a separate membership/read-cursor model.
- The preview UI currently loads the latest 50 messages and supports older-page loading.
- Replies are still a presentation-only quote; the current backend message schema does not persist reply references.
- Attachments, media storage, E2E encryption, durable multi-instance event fan-out, push notifications and multi-device per-recipient read cursors are not claimed complete.
- Browser offline retries are persisted in this preview's local account cache and retry with the same client message ID; this is not yet an encrypted durable outbox.
- Backend test cases were added but must pass the project's test runner before this checkpoint can be called fully verified.

## Acceptance gate
Do not merge into the production branch or build an APK from this preview branch. Verify the isolated account + messaging flow end-to-end first.
