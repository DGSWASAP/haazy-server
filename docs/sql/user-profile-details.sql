-- MariaDB. Apply before starting the profile-details version with JPA_DDL_AUTO=validate.
-- Existing accounts keep their names, emails, grades and credentials.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS avatar_id VARCHAR(16) NOT NULL DEFAULT 'default';
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS introduction VARCHAR(500) NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_errands_performer_status
    ON errands (performer_id, status);
CREATE INDEX IF NOT EXISTS idx_errands_requester_status_created
    ON errands (requester_id, status, created_at, id);
CREATE INDEX IF NOT EXISTS idx_community_posts_user_id
    ON community_posts (user_id);
