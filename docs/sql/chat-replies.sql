-- MariaDB 11.4. Apply after chat-albums.sql, before the new server.
-- Existing plain text quotes intentionally have no inferred relationship.
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS reply_to_message_id BIGINT NULL;
