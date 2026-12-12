-- Apply before deploying the password reset endpoints. No existing account rows are changed.
CREATE TABLE IF NOT EXISTS password_reset_codes (
    user_id BIGINT NOT NULL PRIMARY KEY,
    code_hash VARCHAR(64) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    failures INT NOT NULL,
    security_version BIGINT NOT NULL,
    CONSTRAINT fk_password_reset_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
