-- Apply after chat-history-access.sql, while chat creation/invites/sends and user deletion are paused.
-- Preserve every legacy room/message; no ambiguous rooms are merged or deleted.
ALTER TABLE chat_room_participants MODIFY COLUMN username VARCHAR(254) NOT NULL;
ALTER TABLE chat_messages MODIFY COLUMN sender VARCHAR(254) NOT NULL;
ALTER TABLE chat_messages MODIFY COLUMN content VARCHAR(1000) NOT NULL;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS creator_user_id BIGINT NULL;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS kind VARCHAR(20) NULL;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS context_id BIGINT NULL;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS direct_key VARCHAR(100) NULL;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS last_message_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS identity_migrated BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE chat_rooms r SET kind=CASE WHEN (SELECT COUNT(*) FROM chat_room_participants p WHERE p.chat_room_id=r.id)=2 THEN 'DIRECT' ELSE 'GROUP' END WHERE kind IS NULL;
ALTER TABLE chat_rooms MODIFY COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'GROUP';
CREATE UNIQUE INDEX IF NOT EXISTS uk_chat_room_direct_key ON chat_rooms(direct_key);

ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS sender_id BIGINT NULL;
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS client_request_id VARCHAR(36) NULL;
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS kind VARCHAR(16) NOT NULL DEFAULT 'TEXT';
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS revision BIGINT NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX IF NOT EXISTS uk_chat_message_request ON chat_messages(chat_room_id,sender_id,client_request_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_room_id ON chat_messages(chat_room_id,id);

CREATE TABLE IF NOT EXISTS chat_room_members (
    chat_room_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    joined_at DATETIME(6) NOT NULL,
    visible_after_id BIGINT NOT NULL DEFAULT 0,
    last_read_message_id BIGINT NOT NULL DEFAULT 0,
    history_cutoff DATETIME(6) NULL,
    read_at DATETIME(6) NULL,
    PRIMARY KEY(chat_room_id,user_id),
    INDEX idx_chat_member_user(user_id,chat_room_id),
    CONSTRAINT fk_chat_member_room FOREIGN KEY(chat_room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE
);
-- A current account created after the recorded room/join time is not silently admitted.
-- user_id intentionally has no FK: deleting/rejoining with the same email cannot inherit membership.
INSERT INTO chat_room_members(chat_room_id,user_id,joined_at,visible_after_id,last_read_message_id,history_cutoff)
SELECT r.id,u.id,COALESCE(c.joined_at,r.created_at),0,0,c.joined_at
FROM chat_room_participants p JOIN chat_rooms r ON r.id=p.chat_room_id
LEFT JOIN chat_room_join_cutoffs c ON c.chat_room_id=r.id AND LOWER(TRIM(c.participant_email))=LOWER(TRIM(p.username))
JOIN users u ON LOWER(TRIM(u.email))=LOWER(TRIM(p.username)) AND u.created_at<=COALESCE(c.joined_at,r.created_at)
WHERE r.identity_migrated=FALSE AND (SELECT COUNT(*) FROM users candidate WHERE LOWER(TRIM(candidate.email))=LOWER(TRIM(p.username)))=1
ON DUPLICATE KEY UPDATE user_id=chat_room_members.user_id;

UPDATE chat_rooms r SET creator_user_id=(SELECT MIN(u.id) FROM users u WHERE LOWER(TRIM(u.email))=LOWER(TRIM(r.creator_email)) AND u.created_at<=r.created_at HAVING COUNT(*)=1)
WHERE creator_user_id IS NULL AND identity_migrated=FALSE;
UPDATE chat_messages m SET sender_id=(SELECT MIN(u.id) FROM users u JOIN chat_room_members cm ON cm.user_id=u.id AND cm.chat_room_id=m.chat_room_id
    WHERE LOWER(TRIM(u.email))=LOWER(TRIM(m.sender)) AND u.created_at<=m.created_at AND cm.joined_at<=m.created_at HAVING COUNT(*)=1)
WHERE sender_id IS NULL AND client_request_id IS NULL AND EXISTS(SELECT 1 FROM chat_rooms r WHERE r.id=m.chat_room_id AND r.identity_migrated=FALSE);
UPDATE chat_rooms r SET last_message_id=GREATEST(last_message_id,COALESCE((SELECT MAX(m.id) FROM chat_messages m WHERE m.chat_room_id=r.id),0));
UPDATE chat_rooms SET identity_migrated=TRUE WHERE identity_migrated=FALSE;
ALTER TABLE chat_rooms ALTER COLUMN identity_migrated SET DEFAULT TRUE;

CREATE TABLE IF NOT EXISTS chat_message_photos (
    message_id BIGINT NOT NULL PRIMARY KEY,
    image_hash VARCHAR(64) NOT NULL,
    image_bytes LONGBLOB NULL,
    byte_size INT NOT NULL,
    width INT NOT NULL,
    height INT NOT NULL,
    deleted_at DATETIME(6) NULL,
    CONSTRAINT fk_chat_photo_message FOREIGN KEY(message_id) REFERENCES chat_messages(id) ON DELETE CASCADE
);
-- Legacy duplicate direct rooms stay accessible. On the next open, the server reuses
-- the earliest compatible room under ordered user locks and claims its unique key.
-- Unknown legacy sender IDs stay null; clients must not infer identity from email.
