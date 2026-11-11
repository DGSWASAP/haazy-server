-- MariaDB. Apply before starting the report-block build with JPA_DDL_AUTO=validate.
CREATE TABLE IF NOT EXISTS user_reports (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    target_type VARCHAR(24) NOT NULL,
    target_id BIGINT NOT NULL,
    target_author_id BIGINT NULL,
    container_id BIGINT NULL,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    processed_by BIGINT NULL,
    processed_at DATETIME(6) NULL,
    resolution_note VARCHAR(1000) NULL,
    CONSTRAINT uk_report_request UNIQUE (reporter_id, request_id),
    CONSTRAINT chk_report_result CHECK (
        (status = 'PENDING' AND processed_by IS NULL AND processed_at IS NULL AND resolution_note IS NULL)
        OR (status IN ('RESOLVED', 'DISMISSED') AND processed_by IS NOT NULL
            AND processed_at IS NOT NULL AND resolution_note IS NOT NULL)
    ),
    INDEX idx_report_owner_created (reporter_id, created_at, id),
    INDEX idx_report_status_created (status, created_at, id),
    INDEX idx_report_created (created_at, id)
);

CREATE TABLE IF NOT EXISTS user_blocks (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    blocker_id BIGINT NOT NULL,
    blocked_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_block_pair UNIQUE (blocker_id, blocked_id),
    CONSTRAINT fk_block_blocker FOREIGN KEY (blocker_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_block_blocked FOREIGN KEY (blocked_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT chk_block_distinct_users CHECK (blocker_id <> blocked_id),
    INDEX idx_block_owner_created (blocker_id, created_at, id)
);
