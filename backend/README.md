# Nexa Cloudflare API

The shared API runs on the android-to-iphone Worker and is used by both native apps and the web app. It uses one D1 database (nexa-chat-db) and does not require R2, KV, or a paid add-on for this milestone.

## Identity model
There are no pairing codes anymore. Every device registers once (`POST /v1/devices`) and then picks a unique **username**. Any user can find any other user by username and start a conversation instantly, the same way you'd message someone on WhatsApp by their number — except here the identifier is a chosen name.

## Routes
- `GET /health` — health check.
- `POST /v1/devices` — create a device session; save the returned token securely (Android Keystore / browser storage).
- `GET /v1/me` — the authenticated device's username and whether it is the admin account.
- `GET /v1/username/availability?username=...` — live uniqueness check while the user is typing.
- `POST /v1/username` — claim/change a username. 3-24 characters, letters/numbers/underscore, case-insensitively unique.
- `GET /v1/users/search?q=...` — search other users by (partial) username.
- `POST /v1/conversations/start` — `{ "username": "..." }`; creates (or reuses) a direct conversation with that user.
- `GET /v1/conversations` — your chat list (dashboard).
- `GET /v1/conversations/{id}/status` — the other participant's presence.
- `PATCH /v1/conversations/{id}/peer-alias` — give a friend a local nickname.
- `POST /v1/conversations/{id}/clear` — wipe a chat's messages for both sides.
- `DELETE /v1/conversations/{id}/device` — remove a friend (deletes the conversation).
- `GET /v1/conversations/{id}/messages?after={unix_ms}` — retrieve messages after a timestamp.
- `POST /v1/conversations/{id}/messages` — send a message with `clientMessageId` and `body`.
- `PATCH` / `DELETE /v1/conversations/{id}/messages/{messageId}` — edit or delete your own message.
- `POST /v1/conversations/{id}/attachments`, `PUT/GET /v1/attachments/{id}/chunks/{n}`, `POST /v1/attachments/{id}/complete` — chunked file transfer, up to 25 MB.

All routes above (other than `/health` and `POST /v1/devices`) require `Authorization: Bearer <device-token>`.

## Admin account
A device whose username is **exactly** `Omar_Farhat111` (case-insensitive) gets access to two extra, read-only-by-design routes:
- `GET /v1/admin/users` — directory of every registered username, join date and online status.
- `DELETE /v1/admin/users/{deviceId}` — bans an account: frees its username and invalidates its session token, and removes it from every conversation's member list. It never touches, requests, or exposes anyone's camera, microphone, photos or location — this backend intentionally has no such capability for any account, admin included. Chat history already on the other participant's side is left untouched.

## Security
Device tokens are random 256-bit values; only SHA-256 token hashes are stored. Usernames are unique case-insensitively. Message access is checked against conversation membership. Do not log tokens or message bodies.

## Deployment
The Cloudflare Worker is deployed directly to the existing android-to-iphone Worker with a D1 binding named `DB` pointing to `nexa-chat-db`.

- New database: apply `schema.sql`.
- Existing database (upgrading from the pairing-code version): apply `migration_usernames.sql` once, then deploy this worker.
