-- Run this once against an EXISTING nexa-chat-db to move from the old
-- pairing-code system to the username/friends system. Safe to run on a
-- brand-new database too (it will simply find nothing to touch).
-- wrangler d1 execute nexa-chat-db --remote --file=backend/migration_usernames.sql

ALTER TABLE devices ADD COLUMN username TEXT;
ALTER TABLE devices ADD COLUMN username_lower TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_devices_username_unique ON devices(username_lower);
CREATE INDEX IF NOT EXISTS idx_members_device ON conversation_members(device_id);

DROP TABLE IF EXISTS pairing_codes;
