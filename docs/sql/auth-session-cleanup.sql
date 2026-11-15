-- Run after auth-session-replay.sql with application instances stopped.
ALTER TABLE consumed_refresh_tokens
    ADD COLUMN IF NOT EXISTS expires_at DATETIME(6) NULL;

-- Legacy hashes have no recorded expiry. Keep them through their session's current expiry.
UPDATE consumed_refresh_tokens
SET expires_at = (
    SELECT s.expires_at FROM refresh_sessions s
    WHERE s.id = consumed_refresh_tokens.session_id
)
WHERE expires_at IS NULL;

ALTER TABLE consumed_refresh_tokens
    MODIFY COLUMN expires_at DATETIME(6) NOT NULL;

CREATE INDEX IF NOT EXISTS idx_consumed_refresh_token_expires_at
    ON consumed_refresh_tokens (expires_at);
