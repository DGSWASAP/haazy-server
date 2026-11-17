-- 같은 회원이 같은 게시글에 좋아요를 중복 저장하지 못하도록 (post_id, user_id) 유니크 인덱스를 추가한다.
-- 새 앱 배포 전에 적용한다. 재실행해도 안전하다.
--
-- 1) 이미 중복 저장된 좋아요는 가장 먼저 저장된 1건(id가 가장 작은 행)만 남기고 삭제한다.
--    적용 전에 아래 조회로 삭제될 행 수를 확인한다.
--    SELECT COUNT(*) FROM likes l JOIN likes keep
--      ON keep.post_id = l.post_id AND keep.user_id = l.user_id AND keep.id < l.id;
DELETE l FROM likes l
JOIN likes keep
  ON keep.post_id = l.post_id
 AND keep.user_id = l.user_id
 AND keep.id < l.id;

-- 2) 유니크 인덱스를 추가한다. 1)과 2) 사이에 새 중복이 생겨 실패하면 스크립트를 다시 실행한다.
CREATE UNIQUE INDEX IF NOT EXISTS uk_likes_post_user ON likes (post_id, user_id);
