# Nexa Cloudflare API

The shared API runs on the android-to-iphone Worker and is used by both native apps. It uses one D1 database (nexa-chat-db) and does not require R2, KV, or a paid add-on for this first text-chat milestone.

## Routes
- GET /health — health check.
- POST /v1/devices — create a device session; save the returned token securely (Android Keystore / iOS Keychain).
- POST /v1/pairing-codes — authenticated device creates a six-digit, one-time code valid for five minutes.
- POST /v1/pairing-codes/claim — authenticated second device claims a code and receives the conversation ID.
- GET /v1/pairing-codes/status?code=... — code creator polls until paired or expired.
- GET /v1/conversations/{id}/messages?after={unix_ms} — retrieve messages after a timestamp.
- POST /v1/conversations/{id}/messages — send a message with clientMessageId and body.

All authenticated routes require Authorization: Bearer <device-token>.

## Current limits
This is the first text-only backend milestone. Messages are retrieved by polling; WebSockets and attachment upload/storage are not enabled yet. The UI preview screens in both apps must be wired to these routes before cross-device chat works end to end.

## Security
Device tokens are random 256-bit values; only SHA-256 token hashes are stored. Pairing codes are one-time, expire after five minutes, and claim attempts are rate-limited. Message access is checked against conversation membership. Do not log tokens, pairing codes, or message bodies.

## Deployment
The Cloudflare Worker is deployed directly to the existing android-to-iphone Worker with a D1 binding named DB pointing to nexa-chat-db. No R2 bucket or paid storage service is used.