-- MariaDB 11.4. Apply after chat-sync.sql, before enabling the new server.
-- Keep position 1 in chat_message_photos. No rewriting of existing messages.
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS content_deleted_at DATETIME(6) NULL;
CREATE TABLE IF NOT EXISTS chat_album_photos (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    message_id BIGINT NOT NULL,
    position_no INT NOT NULL,
    image_hash VARCHAR(64) NOT NULL,
    image_bytes LONGBLOB NOT NULL,
    byte_size INT NOT NULL,
    width INT NOT NULL,
    height INT NOT NULL,
    CONSTRAINT uk_chat_album_position UNIQUE (message_id, position_no),
    CONSTRAINT chk_chat_album_position CHECK (position_no BETWEEN 2 AND 5),
    CONSTRAINT fk_chat_album_message FOREIGN KEY (message_id) REFERENCES chat_messages(id) ON DELETE CASCADE
);
