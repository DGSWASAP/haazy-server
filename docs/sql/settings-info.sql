-- MariaDB. Apply before starting the settings-info build.
-- IDs refer to the JWT account ID. No cascading delete is introduced.
CREATE TABLE IF NOT EXISTS support_inquiries (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(5000) NOT NULL,
    status VARCHAR(20) NOT NULL,
    answer VARCHAR(5000) NULL,
    processed_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_inquiry_owner_request UNIQUE (user_id, request_id),
    INDEX idx_inquiry_owner_created (user_id, created_at, id),
    INDEX idx_inquiry_created (created_at, id)
);

CREATE TABLE IF NOT EXISTS notification_preferences (
    user_id BIGINT NOT NULL,
    push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    chat_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    errand_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (user_id)
);
