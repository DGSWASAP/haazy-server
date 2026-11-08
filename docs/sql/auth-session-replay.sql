-- Apply after auth-security-version.sql and before deploying the updated app.
CREATE TABLE IF NOT EXISTS consumed_refresh_tokens (
    token_hash VARCHAR(64) NOT NULL PRIMARY KEY,
    session_id BIGINT NOT NULL,
    CONSTRAINT fk_consumed_refresh_session
        FOREIGN KEY (session_id) REFERENCES refresh_sessions(id) ON DELETE CASCADE
);
