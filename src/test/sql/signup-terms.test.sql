-- Run only in the isolated MariaDB CI service. Refuse to reuse an existing fixture.
CREATE DATABASE haazy_signup_terms_test;
USE haazy_signup_terms_test;
CREATE TABLE users (id BIGINT PRIMARY KEY, nickname VARCHAR(64) NOT NULL);
INSERT INTO users VALUES (1, 'legacy account');

SOURCE signup-terms.sql

CREATE TEMPORARY TABLE assertions (passed BOOLEAN NOT NULL CHECK (passed = TRUE));
INSERT INTO assertions SELECT COUNT(*) = 1 FROM users
 WHERE id = 1 AND nickname = 'legacy account'
   AND accepted_terms_version IS NULL AND terms_accepted_at IS NULL;
INSERT INTO assertions SELECT COUNT(*) = 2 FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND IS_NULLABLE = 'YES'
   AND ((COLUMN_NAME = 'accepted_terms_version' AND DATA_TYPE = 'varchar' AND CHARACTER_MAXIMUM_LENGTH = 64)
     OR (COLUMN_NAME = 'terms_accepted_at' AND DATA_TYPE = 'timestamp' AND DATETIME_PRECISION = 6));

INSERT INTO users (id, nickname, accepted_terms_version, terms_accepted_at)
 VALUES (2, 'new account', 'policy-v2', '2026-12-13 01:02:03.123456');
INSERT INTO assertions SELECT COUNT(*) = 1 FROM users
 WHERE id = 2 AND nickname = 'new account' AND accepted_terms_version = 'policy-v2'
   AND terms_accepted_at = '2026-12-13 01:02:03.123456';
