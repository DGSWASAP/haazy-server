-- chat 기능 마이그레이션
-- 기존 chat_rooms, chat_messages 테이블이 있는 상태에서 한 번 적용합니다.

-- 1. chat_rooms 테이블에 name 컬럼 추가
ALTER TABLE chat_rooms
    ADD COLUMN name VARCHAR(100) NOT NULL DEFAULT '' AFTER id;

-- DEFAULT '' 는 마이그레이션 시 기존 row(없음)를 위한 임시값입니다.
-- 추가 후 DEFAULT 제거 (선택)
ALTER TABLE chat_rooms
    ALTER COLUMN name DROP DEFAULT;

-- 2. 채팅방 참여자 테이블 생성 (1:N, ChatRoom ↔ username)
CREATE TABLE IF NOT EXISTS chat_room_participants (
    chat_room_id BIGINT      NOT NULL,
    username     VARCHAR(50) NOT NULL,
    PRIMARY KEY (chat_room_id, username),
    CONSTRAINT fk_chat_room_participants_room
        FOREIGN KEY (chat_room_id)
        REFERENCES chat_rooms (id)
        ON DELETE CASCADE
);
