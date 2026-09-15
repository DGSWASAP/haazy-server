-- 네이버 간편 로그인 배포 전에 기존 MariaDB/MySQL users 테이블에 한 번 적용합니다.
-- 기존 회원과 Google 연결 정보는 그대로 보존됩니다.
ALTER TABLE users
    ADD COLUMN naver_subject VARCHAR(255) NULL,
    ADD CONSTRAINT uk_users_naver_subject UNIQUE (naver_subject);
