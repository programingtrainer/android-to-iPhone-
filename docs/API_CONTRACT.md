# Nexa shared client API contract

Both the Android client and the web client implement this same contract. All traffic uses HTTPS.

## Identity
- `POST /v1/devices` registers an anonymous device and returns `{ deviceId, token }`. Store the token securely (Android Keystore / `localStorage` on web) — it is the device's only credential.
- `POST /v1/username` claims a unique display name for that device: `{ "username": "Omar_Farhat111" }`. 3-24 characters, letters/numbers/underscore, unique case-insensitively. Returns `409` if taken.
- `GET /v1/username/availability?username=...` is used for live "is this name free?" feedback as the user types.
- `GET /v1/me` returns `{ deviceId, username, isAdmin }` for the signed-in device.

## Finding people and starting a chat
- `GET /v1/users/search?q=...` returns up to 20 matching usernames with online status, excluding yourself.
- `POST /v1/conversations/start` with `{ "username": "..." }` opens a direct conversation with that user (or returns the existing one). No pairing code, no approval step — exactly like starting a new chat by typing a contact's name.

## Messaging
- `GET /v1/conversations` returns the dashboard: every conversation you're part of, the other person's name/nickname, online status and last-seen time.
- `GET /v1/conversations/{id}/messages?after={unix_ms}` returns messages after a timestamp (polling cursor).
- `POST /v1/conversations/{id}/messages` accepts an idempotency ID (`clientMessageId`), and `body`.
- `PATCH` / `DELETE /v1/conversations/{id}/messages/{messageId}` edit or delete your own message (soft delete).
- `POST /v1/conversations/{id}/read` marks the peer's messages as read (blue double check).

## Attachments
- `POST /v1/conversations/{id}/attachments` starts a chunked upload (`name`, `mimeType`, `size`, `clientMessageId`).
- `PUT /v1/attachments/{id}/chunks/{n}` uploads each raw chunk (512 KB chunks, 25 MB cap).
- `POST /v1/attachments/{id}/complete` finalizes the upload into a message.
- `GET /v1/attachments/{id}/chunks/{n}` downloads a chunk.

## Admin
- Only the account whose username is `Omar_Farhat111` may call `GET /v1/admin/users` (directory with join date / online status) and `DELETE /v1/admin/users/{id}` (bans an account — frees the name, revokes its token, removes it from conversations). These routes are deliberately limited to directory + moderation data. They do **not** and will never expose or remotely trigger another user's camera, microphone, photo library or location — that would be surveillance of people who never agreed to it, so it is out of scope for this app regardless of who is asking.

## Security
- TLS in transit; device secrets kept in platform-appropriate secure storage; tokens are random and hashed at rest.
- Usernames are the only public identifier — no phone numbers or emails are collected.
- Validate inputs, cap payload/upload sizes, minimize metadata and never log secrets or message contents.
- This is not end-to-end encrypted; the server can technically read message bodies in transit through the Worker. TLS alone is not E2EE.
