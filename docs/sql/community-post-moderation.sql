-- Apply before deploying code that reads community_posts.hidden.
ALTER TABLE community_posts ADD COLUMN IF NOT EXISTS hidden BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS community_post_moderation (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    rule VARCHAR(100) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    hidden_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    restored_by BIGINT NULL,
    restored_at DATETIME(6) NULL,
    restore_reason VARCHAR(1000) NULL,
    UNIQUE KEY uk_post_moderation_request (hidden_by, request_id),
    INDEX idx_post_moderation_author (author_id, created_at, id),
    INDEX idx_post_moderation_post (post_id, created_at, id)
);
