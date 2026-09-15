-- 배포 전에 기존 MariaDB/MySQL users 테이블에 한 번 적용합니다.
-- 이메일/비밀번호 계정은 보존됩니다. 자동 실행되는 스크립트가 아닙니다.
ALTER TABLE users
    CHANGE COLUMN user_id email VARCHAR(254) NOT NULL,
    ADD COLUMN google_subject VARCHAR(255) NULL,
    ADD CONSTRAINT uk_users_google_subject UNIQUE (google_subject);
