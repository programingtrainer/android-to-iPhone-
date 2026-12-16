# Nexa shared client API contract (draft)

Both native clients implement this same contract. All traffic uses HTTPS/WSS; a pairing code is never a permanent user identity.

## Pairing
- `POST /v1/pairing-codes` creates a cryptographically random, short-lived, single-use code. Store only a hash; default TTL 5 minutes.
- `POST /v1/pairing-codes/claim` accepts `{ "code": "482916", "devicePublicKey": "..." }` and atomically claims the code.
- Rate-limit by IP and device. Return generic errors to reduce code enumeration. Invalidate after claim or expiry.

## Messaging
- `GET /v1/conversations/{id}/messages?cursor=...` returns paginated history.
- `POST /v1/conversations/{id}/messages` accepts an idempotency ID, message type and payload metadata.
- `WSS /v1/realtime?ticket=...` uses a short-lived single-use ticket; events include `message.created`, `message.delivered`, `typing` and `presence`.

## Attachments
- `POST /v1/attachments/upload-intent` returns a scoped, short-lived upload URL.
- Upload to private object storage; complete via `POST /v1/attachments/{id}/complete` after size, MIME and checksum validation.
- Downloads use short-lived signed URLs. Never expose public bucket URLs.

## Security
- TLS in transit; Android Keystore / iOS Keychain for device secrets; token rotation and revocation.
- Pairing codes are random, one-time, short-lived, atomically claimed and rate-limited.
- Do not claim E2EE until a reviewed device-key exchange and authenticated encryption protocol is implemented. TLS alone is not E2EE.
- Validate inputs, cap payload/upload sizes, minimize metadata and never log secrets or message contents.

## Cloudflare target
- Workers: HTTP API and WebSocket entry point.
- Durable Objects: conversation coordination, WebSocket fan-out, ordering and presence.
- D1: devices, pairing-code hashes, conversations and message metadata.
- R2: private attachments with Worker-mediated short-lived access.
