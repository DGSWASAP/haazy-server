-- 배포 전에 MariaDB에 적용합니다. 기존 계정과 토큰은 버전 0으로 시작합니다.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS security_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE refresh_sessions
    ADD COLUMN IF NOT EXISTS security_version BIGINT NOT NULL DEFAULT 0;
