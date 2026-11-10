-- Apply after point-transactions.sql and point-holds.sql, while signup/user deletion is paused.
-- This records unknown legacy history; it NEVER credits existing accounts.
CREATE TABLE IF NOT EXISTS signup_point_grants (
    email_hash VARCHAR(64) NOT NULL,
    state VARCHAR(20) NOT NULL,
    original_user_id BIGINT NOT NULL,
    point_transaction_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    awarded_at DATETIME(6) NULL,
    PRIMARY KEY (email_hash)
);

-- The prefix, UTF-8 SHA-256 and normalization match SignupPointEmailKey.
-- Keep this independent of users/point_transactions (no cascading foreign keys).
-- Reapplying does not replace PAID records or reinterpret absence as non-payment.
INSERT INTO signup_point_grants (email_hash,state,original_user_id,created_at)
SELECT LOWER(SHA2(CONCAT('haazy:signup-points:v1:',LOWER(TRIM(email))),256)),
       'HISTORY_UNKNOWN',id,UTC_TIMESTAMP(6)
FROM users
WHERE LOWER(TRIM(email)) LIKE '%@dgsw.hs.kr'
ON DUPLICATE KEY UPDATE email_hash=signup_point_grants.email_hash;
