-- Use the MariaDB CLI in docs/sql and an isolated test server. Refuse to reuse an existing fixture.
CREATE DATABASE haazy_inbox_migration_test;
USE haazy_inbox_migration_test;
CREATE TABLE users (id BIGINT PRIMARY KEY);
CREATE TABLE refresh_sessions (id BIGINT PRIMARY KEY);
INSERT INTO users VALUES (1);
SOURCE settings-info.sql
SOURCE mobile-push.sql
SOURCE notices.sql

CREATE TEMPORARY TABLE assertions (passed BOOLEAN NOT NULL CHECK (passed = TRUE));
INSERT INTO notification_preferences (user_id, push_enabled) VALUES (1, FALSE);
INSERT INTO push_notifications (id, event_id, event_key, recipient_id, kind, context_id, created_at, expires_at)
VALUES (1, 'legacy', 'legacy', 1, 'CHAT_MESSAGE', 2, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- Documented VARCHAR installation, including existing inbox settings and events.
SOURCE chat-invitations-inbox.sql
SOURCE chat-invitations-inbox.sql
INSERT INTO assertions SELECT COUNT(*) = 1 FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'push_notifications' AND COLUMN_NAME = 'kind'
   AND COLUMN_TYPE = 'varchar(40)' AND IS_NULLABLE = 'NO';
INSERT INTO assertions SELECT COUNT(*) = 1 FROM notification_preferences
 WHERE user_id = 1 AND NOT push_enabled AND notice_enabled;
INSERT INTO assertions SELECT COUNT(*) = 1 FROM push_notifications
 WHERE id = 1 AND kind = 'CHAT_MESSAGE' AND read_at IS NULL AND invitation_status IS NULL;

-- Previous Hibernate schema after the original inbox migration had already run.
ALTER TABLE push_notifications MODIFY kind ENUM(
    'CHAT_MESSAGE','ERRAND_APPLICATION','ERRAND_CANCELLATION_REQUESTED','ERRAND_CANCELLED',
    'ERRAND_COMPLETED','ERRAND_COMPLETION_REQUESTED','ERRAND_REVIEW_OPINION','ERRAND_REVIEW_REQUIRED','ERRAND_SELECTED'
) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL;
INSERT INTO push_notifications (id, event_id, event_key, recipient_id, kind, context_id, created_at, expires_at)
VALUES (2, 'errand', 'errand', 1, 'ERRAND_SELECTED', 3, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
SET @old_type = (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'push_notifications' AND COLUMN_NAME = 'kind');
SOURCE chat-invitations-inbox.sql
INSERT INTO push_notifications (id, event_id, event_key, recipient_id, kind, context_id, created_at, expires_at, invitation_status)
VALUES (3, 'invite', 'invite', 1, 'CHAT_INVITATION', 4, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'PENDING');
SOURCE chat-invitations-inbox.sql
INSERT INTO assertions SELECT COUNT(*) = 1 FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'push_notifications' AND COLUMN_NAME = 'kind'
   AND COLUMN_TYPE = CONCAT(LEFT(@old_type, CHAR_LENGTH(@old_type) - 1), ',''CHAT_INVITATION'')')
   AND COLLATION_NAME = 'utf8mb4_bin' AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT IS NULL;
INSERT INTO assertions SELECT COUNT(*) = 3 FROM push_notifications
 WHERE (id = 1 AND kind = 'CHAT_MESSAGE' AND kind+0 = 1)
    OR (id = 2 AND kind = 'ERRAND_SELECTED' AND kind+0 = 9)
    OR (id = 3 AND kind = 'CHAT_INVITATION' AND kind+0 = 10 AND invitation_status = 'PENDING');

-- A compatible ENUM with the invitation at a different ordinal keeps its existing attributes.
SET @current_type = REPLACE(@old_type, 'enum(', 'enum(''CHAT_INVITATION'',');
EXECUTE IMMEDIATE CONCAT('ALTER TABLE push_notifications MODIFY kind ', @current_type,
                         ' NOT NULL DEFAULT ''CHAT_MESSAGE'' COMMENT ''existing notification kind''');
SOURCE chat-invitations-inbox.sql
SOURCE chat-invitations-inbox.sql
INSERT INTO assertions SELECT COUNT(*) = 1 FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'push_notifications' AND COLUMN_NAME = 'kind'
   AND COLUMN_TYPE = @current_type
   AND COLUMN_DEFAULT = '''CHAT_MESSAGE''' AND COLUMN_COMMENT = 'existing notification kind';
