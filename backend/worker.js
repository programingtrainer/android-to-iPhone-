const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
  "Access-Control-Allow-Headers": "Authorization,Content-Type,X-HTTP-Method-Override",
  "Access-Control-Max-Age": "86400"
};

const ADMIN_USERNAME_LOWER = "omar_farhat111";
const PRESENCE_WINDOW_MS = 45_000;
const USERNAME_RE = /^[\p{L}\p{N}_]{3,24}$/u;

const json = (data, status = 200) => new Response(JSON.stringify(data), {
  status,
  headers: { "Content-Type": "application/json; charset=utf-8", ...CORS }
});
const error = (message, status = 400) => json({ error: message }, status);
const encoder = new TextEncoder();

async function sha256(value) {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2, "0")).join("");
}
function randomHex(bytes = 32) {
  const data = crypto.getRandomValues(new Uint8Array(bytes));
  return [...data].map(x => x.toString(16).padStart(2, "0")).join("");
}
function getIp(request) {
  return request.headers.get("CF-Connecting-IP") || "unknown";
}
async function rateLimit(db, key, maxHits, windowMs) {
  const now = Date.now();
  const start = Math.floor(now / windowMs) * windowMs;
  await db.prepare(`
    INSERT INTO rate_limits (bucket_key, window_started_at, hits)
    VALUES (?, ?, 1)
    ON CONFLICT(bucket_key) DO UPDATE SET
      window_started_at = excluded.window_started_at,
      hits = CASE WHEN rate_limits.window_started_at = excluded.window_started_at
        THEN rate_limits.hits + 1 ELSE 1 END
  `).bind(key, start).run();
  const row = await db.prepare("SELECT hits FROM rate_limits WHERE bucket_key = ?")
    .bind(key).first();
  return (row?.hits || 0) <= maxHits;
}
async function authenticate(request, db) {
  const header = request.headers.get("Authorization") || "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : "";
  if (!/^[a-f0-9]{64}$/.test(token)) return null;
  const tokenHash = await sha256(token);
  const device = await db.prepare("SELECT id, username FROM devices WHERE token_hash = ?")
    .bind(tokenHash).first();
  if (!device) return null;
  const now = Date.now();
  await db.prepare("UPDATE devices SET last_seen_at = ? WHERE id = ? AND last_seen_at < ?")
    .bind(now, device.id, now - 15_000).run();
  return { id: device.id, username: device.username || null };
}
async function isMember(db, conversationId, deviceId) {
  return !!(await db.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ? AND device_id = ?"
  ).bind(conversationId, deviceId).first());
}
function isAdmin(device) {
  return !!device.username && device.username.toLowerCase() === ADMIN_USERNAME_LOWER;
}
async function findConversationBetween(db, a, b) {
  return await db.prepare(`
    SELECT mine.conversation_id AS conversationId
    FROM conversation_members mine
    JOIN conversation_members other ON other.conversation_id = mine.conversation_id AND other.device_id = ?
    WHERE mine.device_id = ?
    LIMIT 1
  `).bind(b, a).first();
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const method = request.headers.get("X-HTTP-Method-Override") || request.method;
    const db = env.DB;

    try {
      if (request.method === "GET" && path === "/") {
        return json({ name: "Nexa API", status: "online", version: "0.2.0" });
      }
      if (request.method === "GET" && path === "/health") {
        const row = await db.prepare("SELECT 1 AS ok").first();
        return json({ ok: row?.ok === 1, service: "nexa-api" });
      }

      if (request.method === "POST" && path === "/v1/devices") {
        if (!(await rateLimit(db, "register:" + getIp(request), 20, 60 * 60 * 1000)))
          return error("Too many registration attempts. Try again later.", 429);
        const id = crypto.randomUUID();
        const token = randomHex(32);
        const now = Date.now();
        await db.prepare(
          "INSERT INTO devices (id, token_hash, created_at, last_seen_at) VALUES (?, ?, ?, ?)"
        ).bind(id, await sha256(token), now, now).run();
        return json({ deviceId: id, token, createdAt: now }, 201);
      }

      // Username availability can be checked before full auth is required,
      // but we still need a device session so we can rate limit sensibly.
      const device = await authenticate(request, db);
      if (!device) return error("A valid device session is required.", 401);
      const deviceId = device.id;

      if (request.method === "GET" && path === "/v1/me") {
        return json({ deviceId, username: device.username, isAdmin: isAdmin(device) });
      }

      if (request.method === "GET" && path === "/v1/username/availability") {
        const raw = String(url.searchParams.get("username") || "").trim();
        if (!USERNAME_RE.test(raw)) return json({ available: false, reason: "invalid" });
        const lower = raw.toLowerCase();
        const existing = await db.prepare("SELECT id FROM devices WHERE username_lower = ?").bind(lower).first();
        const available = !existing || existing.id === deviceId;
        return json({ available, reason: available ? null : "taken" });
      }

      if (request.method === "POST" && path === "/v1/username") {
        if (!(await rateLimit(db, "set-username:" + deviceId, 20, 60 * 60 * 1000)))
          return error("Too many attempts. Try again later.", 429);
        const body = await request.json().catch(() => null);
        const username = String(body?.username || "").trim();
        if (!USERNAME_RE.test(username))
          return error("Usernames must be 3-24 characters: letters, numbers, and underscores only.");
        const lower = username.toLowerCase();
        const existing = await db.prepare("SELECT id FROM devices WHERE username_lower = ?").bind(lower).first();
        if (existing && existing.id !== deviceId) return error("This name is already taken.", 409);
        try {
          await db.prepare("UPDATE devices SET username = ?, username_lower = ? WHERE id = ?")
            .bind(username, lower, deviceId).run();
        } catch (e) {
          return error("This name is already taken.", 409);
        }
        return json({ username, isAdmin: lower === ADMIN_USERNAME_LOWER }, 201);
      }

      if (!device.username) return error("Choose a username before continuing.", 409);

      if (request.method === "GET" && path === "/v1/users/search") {
        const q = String(url.searchParams.get("q") || "").trim().toLowerCase();
        if (q.length < 1) return json({ users: [] });
        const rows = await db.prepare(`
          SELECT id AS deviceId, username, last_seen_at AS lastSeenAt,
            CASE WHEN last_seen_at >= ? THEN 1 ELSE 0 END AS online
          FROM devices
          WHERE username_lower LIKE ? AND id <> ? AND username IS NOT NULL
          ORDER BY (username_lower = ?) DESC, username_lower ASC
          LIMIT 20
        `).bind(Date.now() - PRESENCE_WINDOW_MS, "%" + q.replace(/[%_]/g, "") + "%", deviceId, q).all();
        return json({ users: rows.results || [] });
      }

      if (request.method === "POST" && path === "/v1/conversations/start") {
        if (!(await rateLimit(db, "start-conv:" + deviceId, 40, 60 * 60 * 1000)))
          return error("Too many attempts. Try again later.", 429);
        const body = await request.json().catch(() => null);
        const username = String(body?.username || "").trim().toLowerCase();
        if (!username) return error("Enter a username to message.");
        const target = await db.prepare("SELECT id, username FROM devices WHERE username_lower = ?").bind(username).first();
        if (!target) return error("No user with this name was found.", 404);
        if (target.id === deviceId) return error("You cannot message yourself.");
        const existing = await findConversationBetween(db, deviceId, target.id);
        if (existing) return json({ conversationId: existing.conversationId, created: false });
        const conversationId = crypto.randomUUID();
        const now = Date.now();
        await db.batch([
          db.prepare("INSERT INTO conversations (id, created_at) VALUES (?, ?)").bind(conversationId, now),
          db.prepare("INSERT INTO conversation_members (conversation_id, device_id) VALUES (?, ?)").bind(conversationId, deviceId),
          db.prepare("INSERT INTO conversation_members (conversation_id, device_id) VALUES (?, ?)").bind(conversationId, target.id)
        ]);
        return json({ conversationId, created: true, peerName: target.username }, 201);
      }

      // ---- Admin (read-only directory + account moderation; never exposes
      // or triggers any other user's camera, microphone or location) ----
      if (path === "/v1/admin/users" && request.method === "GET") {
        if (!isAdmin(device)) return error("Not authorized.", 403);
        const rows = await db.prepare(`
          SELECT id AS deviceId, username, created_at AS createdAt, last_seen_at AS lastSeenAt,
            CASE WHEN last_seen_at >= ? THEN 1 ELSE 0 END AS online
          FROM devices
          ORDER BY created_at DESC
          LIMIT 300
        `).bind(Date.now() - PRESENCE_WINDOW_MS).all();
        return json({ users: rows.results || [] });
      }
      const adminDeleteMatch = path.match(/^\/v1\/admin\/users\/([0-9a-f-]+)$/i);
      if (adminDeleteMatch && request.method === "DELETE") {
        if (!isAdmin(device)) return error("Not authorized.", 403);
        const targetId = adminDeleteMatch[1];
        if (targetId === deviceId) return error("You cannot remove your own admin account here.");
        const target = await db.prepare("SELECT id FROM devices WHERE id = ?").bind(targetId).first();
        if (!target) return error("User not found.", 404);
        // Ban the account: free the username, invalidate its session token and
        // drop it from every conversation's member list. Message history the
        // other side already has is left untouched for them.
        await db.batch([
          db.prepare("DELETE FROM conversation_members WHERE device_id = ?").bind(targetId),
          db.prepare("UPDATE devices SET username = NULL, username_lower = NULL, token_hash = ? WHERE id = ?")
            .bind(await sha256(randomHex(32) + targetId + Date.now()), targetId)
        ]);
        return json({ removed: true, deviceId: targetId });
      }

      // Conversation and friends management
      if (request.method === "GET" && path === "/v1/conversations") {
        const rows = await db.prepare(`
          SELECT c.id AS conversationId, c.created_at AS createdAt,
            peer.id AS peerDeviceId, COALESCE(cm.peer_alias, peer.username, 'Nexa user') AS peerName,
            peer.last_seen_at AS lastSeenAt,
            CASE WHEN peer.last_seen_at >= ? THEN 1 ELSE 0 END AS online
          FROM conversation_members mine
          JOIN conversations c ON c.id = mine.conversation_id
          JOIN conversation_members other ON other.conversation_id = c.id AND other.device_id <> mine.device_id
          JOIN devices peer ON peer.id = other.device_id
          LEFT JOIN conversation_members cm ON cm.conversation_id = c.id AND cm.device_id = mine.device_id
          WHERE mine.device_id = ?
          ORDER BY c.created_at DESC
        `).bind(Date.now() - PRESENCE_WINDOW_MS, deviceId).all();
        return json({ conversations: rows.results || [] });
      }

      const conversationStatus = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/status$/i);
      if (conversationStatus && request.method === "GET") {
        const conversationId = conversationStatus[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        const peer = await db.prepare(`
          SELECT d.id AS deviceId, COALESCE(mine.peer_alias, d.username, 'Nexa user') AS name,
            d.last_seen_at AS lastSeenAt,
            CASE WHEN d.last_seen_at >= ? THEN 1 ELSE 0 END AS online
          FROM conversation_members mine
          JOIN conversation_members other ON other.conversation_id = mine.conversation_id AND other.device_id <> mine.device_id
          JOIN devices d ON d.id = other.device_id
          WHERE mine.conversation_id = ? AND mine.device_id = ?
          LIMIT 1
        `).bind(Date.now() - PRESENCE_WINDOW_MS, conversationId, deviceId).first();
        return json({ peer: peer || null });
      }

      const renameMatch = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/peer-alias$/i);
      if (renameMatch && method === "PATCH") {
        const conversationId = renameMatch[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        const body = await request.json().catch(() => null);
        const alias = String(body?.name || "").trim().slice(0, 60);
        if (!alias) return error("Enter a name.");
        await db.prepare("UPDATE conversation_members SET peer_alias = ? WHERE conversation_id = ? AND device_id = ?")
          .bind(alias, conversationId, deviceId).run();
        return json({ updated: true, name: alias });
      }

      const clearConversation = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/clear$/i);
      if (clearConversation && request.method === "POST") {
        const conversationId = clearConversation[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        await db.batch([
          db.prepare("DELETE FROM attachment_chunks WHERE attachment_id IN (SELECT id FROM attachments WHERE conversation_id = ?)").bind(conversationId),
          db.prepare("DELETE FROM attachments WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM messages WHERE conversation_id = ?").bind(conversationId)
        ]);
        return json({ cleared: true, conversationId });
      }

      const deleteConversation = path.match(/^\/v1\/conversations\/([0-9a-f-]+)$/i);
      if (deleteConversation && request.method === "DELETE") {
        const conversationId = deleteConversation[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        await db.batch([
          db.prepare("DELETE FROM attachment_chunks WHERE attachment_id IN (SELECT id FROM attachments WHERE conversation_id = ?)").bind(conversationId),
          db.prepare("DELETE FROM attachments WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM messages WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM conversation_members WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM conversations WHERE id = ?").bind(conversationId)
        ]);
        return json({ deleted: true, conversationId });
      }

      const removePeer = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/device$/i);
      if (removePeer && request.method === "DELETE") {
        const conversationId = removePeer[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        const peer = await db.prepare("SELECT device_id AS deviceId FROM conversation_members WHERE conversation_id = ? AND device_id <> ? LIMIT 1")
          .bind(conversationId, deviceId).first();
        if (!peer) return error("No friend found in this chat.", 404);
        await db.batch([
          db.prepare("DELETE FROM attachment_chunks WHERE attachment_id IN (SELECT id FROM attachments WHERE conversation_id = ?)").bind(conversationId),
          db.prepare("DELETE FROM attachments WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM messages WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM conversation_members WHERE conversation_id = ?").bind(conversationId),
          db.prepare("DELETE FROM conversations WHERE id = ?").bind(conversationId)
        ]);
        return json({ removed: true, peerDeviceId: peer.deviceId });
      }

      const messageAction = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/messages\/([0-9a-f-]+)$/i);
      if (messageAction && (method === "PATCH" || method === "DELETE")) {
        const conversationId = messageAction[1], messageId = messageAction[2];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        const message = await db.prepare("SELECT id, sender_device_id AS senderDeviceId, deleted_at AS deletedAt FROM messages WHERE id = ? AND conversation_id = ?")
          .bind(messageId, conversationId).first();
        if (!message) return error("Message not found.", 404);
        if (message.senderDeviceId !== deviceId) return error("You can only change your own messages.", 403);
        if (message.deletedAt != null) return error("This message was already deleted.", 409);
        const now = Date.now();
        if (method === "DELETE") {
          await db.prepare("UPDATE messages SET body = '', deleted_at = ?, updated_at = ? WHERE id = ?")
            .bind(now, now, messageId).run();
          return json({ deleted: true, messageId, deletedAt: now });
        }
        const body = await request.json().catch(() => null);
        const text = typeof body?.body === "string" ? body.body.trim() : "";
        if (!text || text.length > 4000) return error("Message must contain 1 to 4000 characters.");
        await db.prepare("UPDATE messages SET body = ?, edited_at = ?, updated_at = ? WHERE id = ?")
          .bind(text, now, now, messageId).run();
        return json({ updated: true, messageId, body: text, editedAt: now });
      }

      const markRead = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/read$/i);
      if (markRead && request.method === "POST") {
        const conversationId = markRead[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        const now = Date.now();
        await db.prepare("UPDATE messages SET read_at = ?, updated_at = ? WHERE conversation_id = ? AND sender_device_id <> ? AND read_at IS NULL AND deleted_at IS NULL")
          .bind(now, now, conversationId, deviceId).run();
        return json({ read: true, readAt: now });
      }

      const attachmentStart = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/attachments$/i);
      if (attachmentStart && request.method === "POST") {
        const conversationId = attachmentStart[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);
        if (!(await rateLimit(db, "attachment-init:" + deviceId, 20, 60 * 60 * 1000))) return error("Attachment upload limit reached. Try again later.", 429);
        const body = await request.json().catch(() => null);
        const name = String(body?.name || "").trim().slice(0, 180);
        const mime = String(body?.mimeType || "application/octet-stream").slice(0, 120);
        const size = Number(body?.size);
        const clientMessageId = String(body?.clientMessageId || "");
        if (!name || !Number.isSafeInteger(size) || size < 1 || size > 25 * 1024 * 1024) return error("File must be between 1 byte and 25 MB.");
        if (!/^[a-zA-Z0-9_-]{8,80}$/.test(clientMessageId)) return error("Invalid client message ID.");
        const chunkSize = 512 * 1024, chunkCount = Math.ceil(size / chunkSize), id = crypto.randomUUID(), now = Date.now();
        await db.batch([
          db.prepare("INSERT INTO attachments (id, conversation_id, sender_device_id, file_name, mime_type, file_size, chunk_size, chunk_count, created_at, client_message_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
            .bind(id, conversationId, deviceId, name, mime, size, chunkSize, chunkCount, now, clientMessageId)
        ]);
        return json({ attachmentId: id, chunkSize, chunkCount, createdAt: now }, 201);
      }

      const completeMatch = path.match(/^\/v1\/attachments\/([0-9a-f-]+)\/complete$/i);
      if (completeMatch && request.method === "POST") {
        const attachmentId = completeMatch[1];
        const attachment = await db.prepare("SELECT id, conversation_id AS conversationId, sender_device_id AS senderDeviceId, client_message_id AS clientMessageId, chunk_count AS chunkCount, created_at AS createdAt FROM attachments WHERE id = ?").bind(attachmentId).first();
        if (!attachment || !(await isMember(db, attachment.conversationId, deviceId))) return error("Attachment not found.", 404);
        if (attachment.senderDeviceId !== deviceId) return error("Only the sender can complete this attachment.", 403);
        const uploaded = await db.prepare("SELECT COUNT(*) AS total FROM attachment_chunks WHERE attachment_id = ?").bind(attachmentId).first();
        if ((uploaded?.total || 0) !== attachment.chunkCount) return error("Attachment upload is incomplete.", 409);
        await db.prepare("INSERT INTO messages (id, conversation_id, sender_device_id, client_message_id, body, created_at, attachment_id, updated_at) VALUES (?, ?, ?, ?, '', ?, ?, ?) ON CONFLICT(sender_device_id, client_message_id) DO NOTHING")
          .bind(crypto.randomUUID(), attachment.conversationId, deviceId, attachment.clientMessageId, attachment.createdAt, attachmentId, attachment.createdAt).run();
        return json({ completed: true, attachmentId });
      }

      const chunkMatch = path.match(/^\/v1\/attachments\/([0-9a-f-]+)\/chunks\/(\d+)$/i);
      if (chunkMatch) {
        const attachmentId = chunkMatch[1], index = Number(chunkMatch[2]);
        const attachment = await db.prepare("SELECT id, conversation_id AS conversationId, sender_device_id AS senderDeviceId, file_size AS fileSize, chunk_size AS chunkSize, chunk_count AS chunkCount FROM attachments WHERE id = ?").bind(attachmentId).first();
        if (!attachment || !(await isMember(db, attachment.conversationId, deviceId))) return error("Attachment not found.", 404);
        if (!Number.isSafeInteger(index) || index < 0 || index >= attachment.chunkCount) return error("Invalid chunk index.");
        if (request.method === "PUT") {
          if (attachment.senderDeviceId !== deviceId) return error("Only the sender can upload this attachment.", 403);
          const bytes = new Uint8Array(await request.arrayBuffer());
          const expected = Math.min(attachment.chunkSize, attachment.fileSize - index * attachment.chunkSize);
          if (bytes.byteLength !== expected) return error("Chunk size does not match the expected size.");
          await db.prepare("INSERT INTO attachment_chunks (attachment_id, chunk_index, data, created_at) VALUES (?, ?, ?, ?) ON CONFLICT(attachment_id, chunk_index) DO UPDATE SET data = excluded.data, created_at = excluded.created_at")
            .bind(attachmentId, index, bytes, Date.now()).run();
          return json({ uploaded: true, chunkIndex: index, bytes: bytes.byteLength });
        }
        if (request.method === "GET") {
          const row = await db.prepare("SELECT data FROM attachment_chunks WHERE attachment_id = ? AND chunk_index = ?").bind(attachmentId, index).first();
          if (!row?.data) return error("Attachment chunk is not uploaded yet.", 404);
          return new Response(row.data, { status: 200, headers: { ...CORS, "Content-Type": "application/octet-stream", "Cache-Control": "private, no-store" } });
        }
      }

      const messagesMatch = path.match(/^\/v1\/conversations\/([0-9a-f-]+)\/messages$/i);
      if (messagesMatch) {
        const conversationId = messagesMatch[1];
        if (!(await isMember(db, conversationId, deviceId))) return error("Conversation not found.", 404);

        if (request.method === "GET") {
          await db.prepare("UPDATE messages SET delivered_at = COALESCE(delivered_at, ?), updated_at = CASE WHEN delivered_at IS NULL THEN ? ELSE updated_at END WHERE conversation_id = ? AND sender_device_id <> ? AND deleted_at IS NULL")
            .bind(Date.now(), Date.now(), conversationId, deviceId).run();
          const after = Math.max(0, Number(url.searchParams.get("after") || 0));
          const afterId = String(url.searchParams.get("afterId") || "");
          const limit = Math.min(200, Math.max(1, Number(url.searchParams.get("limit") || 50)));
          const result = await db.prepare(
            "SELECT m.id, m.sender_device_id AS senderDeviceId, m.client_message_id AS clientMessageId, m.body, m.created_at AS createdAt, m.edited_at AS editedAt, m.deleted_at AS deletedAt, m.delivered_at AS deliveredAt, m.read_at AS readAt, a.id AS attachmentId, a.file_name AS attachmentName, a.mime_type AS attachmentMimeType, a.file_size AS attachmentSize, a.chunk_count AS attachmentChunkCount FROM messages m LEFT JOIN attachments a ON a.id = m.attachment_id WHERE m.conversation_id = ? AND (m.created_at > ? OR (m.created_at = ? AND m.id > ?)) ORDER BY m.created_at ASC, m.id ASC LIMIT ?"
          ).bind(conversationId, after, after, afterId, limit).all();
          return json({ messages: result.results || [] });
        }

        if (request.method === "POST") {
          const body = await request.json().catch(() => null);
          const text = typeof body?.body === "string" ? body.body.trim() : "";
          const clientMessageId = String(body?.clientMessageId || "");
          if (!text || text.length > 4000) return error("Message must contain 1 to 4000 characters.");
          if (!/^[a-zA-Z0-9_-]{8,80}$/.test(clientMessageId)) return error("Invalid client message ID.");
          const id = crypto.randomUUID();
          const now = Date.now();
          const peer = await db.prepare("SELECT d.last_seen_at AS lastSeenAt FROM conversation_members cm JOIN devices d ON d.id = cm.device_id WHERE cm.conversation_id = ? AND cm.device_id <> ? LIMIT 1")
            .bind(conversationId, deviceId).first();
          const deliveredAt = peer && peer.lastSeenAt >= now - PRESENCE_WINDOW_MS ? now : null;
          const latest = await db.prepare("SELECT MAX(created_at) AS latest FROM messages WHERE conversation_id = ?").bind(conversationId).first();
          const createdAt = Math.max(now, Number(latest?.latest || 0) + 1);
          await db.prepare(
            "INSERT INTO messages (id, conversation_id, sender_device_id, client_message_id, body, created_at, updated_at, delivered_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(sender_device_id, client_message_id) DO NOTHING"
          ).bind(id, conversationId, deviceId, clientMessageId, text, createdAt, createdAt, deliveredAt).run();
          const saved = await db.prepare(
            "SELECT id, sender_device_id AS senderDeviceId, client_message_id AS clientMessageId, body, created_at AS createdAt, edited_at AS editedAt, deleted_at AS deletedAt, delivered_at AS deliveredAt, read_at AS readAt FROM messages WHERE sender_device_id = ? AND client_message_id = ?"
          ).bind(deviceId, clientMessageId).first();
          return json({ message: saved }, 201);
        }
      }

      return error("Route not found.", 404);
    } catch (err) {
      console.error("Nexa API error:", err instanceof Error ? err.message : "unknown");
      return error("Internal server error.", 500);
    }
  }
};
