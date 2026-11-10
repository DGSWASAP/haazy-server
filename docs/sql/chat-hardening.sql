-- 채팅 보안/안정성 수정에 따른 컬럼 길이 조정. 앱 배포 전에 적용하세요. (멱등: 여러 번 실행해도 안전)
-- 이메일은 최대 254자인데 기존 컬럼은 50자라, 긴 이메일 사용자의 방 참여/메시지 저장이 실패하던 문제를 고칩니다.
ALTER TABLE chat_room_participants MODIFY COLUMN username VARCHAR(254) NOT NULL;
ALTER TABLE chat_messages MODIFY COLUMN sender VARCHAR(254) NOT NULL;

-- 메시지 본문 최대 길이를 1000자로 맞춥니다. (앱에서도 1000자를 초과하면 거부)
ALTER TABLE chat_messages MODIFY COLUMN content VARCHAR(1000) NOT NULL;

-- 기존에 저장된 방 이름 중 제어 문자/HTML 태그 문자가 들어간 데이터를 정리합니다.
-- (신규 생성은 앱에서 거부하지만, 이미 저장된 값은 별도로 정리해야 합니다.)
UPDATE chat_rooms
SET name = TRIM(REGEXP_REPLACE(REGEXP_REPLACE(name, '[[:cntrl:]]', ''), '[<>]', ''))
WHERE name REGEXP '[[:cntrl:]]' OR name REGEXP '[<>]';
