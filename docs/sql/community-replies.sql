-- Apply once before starting the application with JPA_DDL_AUTO=validate.
-- Existing top-level comments retain a NULL parent_id.
ALTER TABLE comments
    ADD COLUMN parent_id BIGINT NULL,
    ADD INDEX idx_comments_parent_created (parent_id, created_at, id),
    ADD CONSTRAINT fk_comments_parent
        FOREIGN KEY (parent_id) REFERENCES comments (id)
        ON DELETE CASCADE;
