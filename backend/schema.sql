CREATE TABLE devices (id TEXT PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL);
CREATE TABLE pairing_codes (code_hash TEXT PRIMARY KEY, creator_device_id TEXT NOT NULL, expires_at INTEGER NOT NULL, used_at INTEGER, created_at INTEGER NOT NULL, conversation_id TEXT, FOREIGN KEY (creator_device_id) REFERENCES devices(id));
CREATE INDEX idx_pairing_expiry ON pairing_codes(expires_at);
CREATE TABLE conversations (id TEXT PRIMARY KEY, created_at INTEGER NOT NULL);
CREATE TABLE conversation_members (conversation_id TEXT NOT NULL, device_id TEXT NOT NULL, PRIMARY KEY (conversation_id, device_id), FOREIGN KEY (conversation_id) REFERENCES conversations(id), FOREIGN KEY (device_id) REFERENCES devices(id));
CREATE TABLE messages (id TEXT PRIMARY KEY, conversation_id TEXT NOT NULL, sender_device_id TEXT NOT NULL, client_message_id TEXT NOT NULL, body TEXT NOT NULL, created_at INTEGER NOT NULL, UNIQUE(sender_device_id, client_message_id), FOREIGN KEY (conversation_id) REFERENCES conversations(id), FOREIGN KEY (sender_device_id) REFERENCES devices(id));
CREATE INDEX idx_messages_conversation_time ON messages(conversation_id, created_at);
CREATE TABLE rate_limits (bucket_key TEXT PRIMARY KEY, window_started_at INTEGER NOT NULL, hits INTEGER NOT NULL);