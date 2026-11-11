-- Apply before deploying the follow-up security branch (JPA_DDL_AUTO=validate).
-- Every app instance must use the same table/database. No raw IP/email is stored.
CREATE TABLE IF NOT EXISTS security_rate_limits (
    bucket_key VARCHAR(64) NOT NULL PRIMARY KEY,
    tokens DOUBLE NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    INDEX idx_security_rate_limit_expiry (expires_at)
) ENGINE=InnoDB;
