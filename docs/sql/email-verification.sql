CREATE TABLE IF NOT EXISTS email_verifications (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(254) NOT NULL,
    code_hash VARCHAR(100) NOT NULL,
    code_expires_at DATETIME NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    last_sent_at DATETIME NOT NULL,
    signup_token_hash VARCHAR(64) NULL,
    verified_until DATETIME NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_email_verifications_email UNIQUE (email)
);
