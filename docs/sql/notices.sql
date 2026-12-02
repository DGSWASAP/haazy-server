-- MariaDB. 공지 게시판(notice) 빌드를 시작하기 전에 적용합니다. 재실행할 수 있습니다.
-- author_id는 작성한 관리자의 users.id입니다. 관리자 계정이 삭제돼도 공지는 남도록 외래 키를 두지 않습니다.
CREATE TABLE IF NOT EXISTS notices (
    id BIGINT NOT NULL AUTO_INCREMENT,
    author_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(5000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_notice_created (created_at, id)
);
