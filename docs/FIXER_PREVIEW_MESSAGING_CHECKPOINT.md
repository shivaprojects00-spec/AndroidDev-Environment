# FIXER Preview — Messaging and Sections Checkpoint

## Scope delivered

This checkpoint changes only `preview-web/` on `preview/fixer-isolated-foundation`. It does not modify Android source, production API code, production databases, or production Render configuration.

### Sections
- Messages
- Find people
- My profile
- Activity
- Notifications
- Settings
- Security
- Storage & data
- Help centre

### Interactive messaging in browser preview
- Conversation selection and username-based sample contact search
- Inbox/archive filtering, archive/restore and pin/unpin
- Message search within the selected conversation
- Send, reply, edit-own-message, delete-own-message, copy and emoji reaction controls
- Local draft persistence and local preview state persistence
- Simulated offline queue: messages are marked queued while the browser reports offline, then marked sent when it reports online
- Message activity feed and unread navigation badge preference

### Other interactive preview functions
- Profile display name and about text save locally and persist across reloads
- Privacy preference toggles persist locally
- Notification preferences: in-app alert, unread badge, sound preference flag and quiet mode
- Theme selection, preview JSON export, local preview reset and storage-size indicator
- Help and security information panels

## Verification performed

- JavaScript parsed successfully in the V8 runtime.
- All JavaScript DOM ID references were checked against the HTML; no missing IDs.
- Duplicate HTML IDs: none.
- Every navigation item has a matching view section.
- Runtime smoke harness passed: initial state load, message send, offline queue, queue flush, profile persistence, notification preference persistence, conversation selection, reply, edit, reaction, pin, archive and username search.

## Deliberate preview boundaries

- This remains sample-data browser preview. It does not create or authenticate real accounts.
- Preview messages and preferences are saved in this browser's local storage only.
- Offline queue is a UI simulation, not a durable server sync queue.
- Firebase push, Android notification delivery, attachments, live WebSocket, end-to-end encryption, calls and production user data are not connected.
- Security panels describe the current backend design and clearly mark unfinished capabilities. No claim of E2E encryption is made.

## Acceptance gate

Do not merge this checkpoint into the production branch or build an APK from it. Next foundation is isolated API integration with explicit sign-in and data-boundary tests, followed by separate backend messaging reliability work.
