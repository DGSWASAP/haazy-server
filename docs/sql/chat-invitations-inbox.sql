-- MariaDB. Apply after mobile-push.sql, settings-info.sql and notices.sql, before the new server starts.

-- Older Hibernate schemas use an ENUM. Append the value so existing ordinals stay intact.
-- Leave compatible columns alone. Reject unexpected attributes instead of resetting them with MODIFY.
SET @invitation_kind_ddl = (
    SELECT CASE
        WHEN (DATA_TYPE = 'varchar' AND CHARACTER_MAXIMUM_LENGTH >= CHAR_LENGTH('CHAT_INVITATION'))
          OR (DATA_TYPE = 'enum' AND BINARY COLUMN_TYPE REGEXP '[(,]''CHAT_INVITATION''[,)]')
            THEN 'DO 0'
        WHEN DATA_TYPE = 'enum' AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT IS NULL
             AND EXTRA = '' AND COLUMN_COMMENT = ''
             AND BINARY COLUMN_TYPE REGEXP '^enum[(]''[A-Z0-9_]+''(,''[A-Z0-9_]+'')*[)]$'
            THEN CONCAT('ALTER TABLE push_notifications WAIT 5 MODIFY COLUMN kind ',
                        LEFT(COLUMN_TYPE, CHAR_LENGTH(COLUMN_TYPE) - 1), ',''CHAT_INVITATION'')',
                        ' CHARACTER SET ', CHARACTER_SET_NAME, ' COLLATE ', COLLATION_NAME,
                        ' NOT NULL, ALGORITHM=INSTANT, LOCK=NONE')
    END
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'push_notifications' AND COLUMN_NAME = 'kind'
);
EXECUTE IMMEDIATE COALESCE(@invitation_kind_ddl,
    'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''Review the definition of push_notifications.kind before migrating''');

ALTER TABLE notification_preferences ADD COLUMN IF NOT EXISTS notice_enabled BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE push_notifications ADD COLUMN IF NOT EXISTS read_at DATETIME(6) NULL;
ALTER TABLE push_notifications ADD COLUMN IF NOT EXISTS invitation_status VARCHAR(12) NULL;
CREATE INDEX IF NOT EXISTS idx_push_notification_recipient_created
    ON push_notifications (recipient_id, created_at, id);
CREATE INDEX IF NOT EXISTS idx_push_invitation_pending
    ON push_notifications (context_id, recipient_id, invitation_status);

CREATE TABLE IF NOT EXISTS notice_notification_reads (
    user_id BIGINT NOT NULL,
    notice_id BIGINT NOT NULL,
    read_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, notice_id),
    CONSTRAINT fk_notice_read_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_notice_read_notice FOREIGN KEY (notice_id) REFERENCES notices(id) ON DELETE CASCADE
);
