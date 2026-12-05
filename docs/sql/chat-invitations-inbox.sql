-- MariaDB. Apply after mobile-push.sql, settings-info.sql and notices.sql, before the new server starts.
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
