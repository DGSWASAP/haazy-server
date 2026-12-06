# 커뮤니티 사진과 내 좋아요 상태

## 운영 적용

기존 MariaDB에서는 새 서버 시작 전에 `docs/sql/community-post-photos.sql`을 적용합니다.
기존 게시글은 그대로 유지됩니다. 사진은 해당 게시글 삭제 시 함께 삭제됩니다.

## 앱 연동

모든 요청에 기존 Bearer JWT 인증을 사용합니다.

- 사진이 없는 새 글: 기존 `POST /community/posts` JSON 그대로 사용.
- 사진이 있는 새 글: `POST /community/posts/with-photos`에 multipart 파트 `post`
  (Content-Type `application/json`, 기존 `categoryId`, `title`, `content`)와 같은 이름으로
  반복한 `photos` 파트(선택 순서대로 JPEG/PNG 1~5장, 원본 총 5MiB 이하)를 보냅니다.
  사진 중 하나라도 잘못되면 게시글까지 저장하지 않습니다.
- 생성·목록·상세·수정 응답에 `imageUrls` 배열이 추가됩니다. 사진은 인증된 상대 URL에서
  JPEG로 조회합니다. 앱은 API 기준 URL을 붙이고 Bearer 인증을 넣어야 합니다.
  원본의 EXIF/GPS는 제거하고 최대 변 2048px로 저장합니다. 제목과 본문 수정은 첨부를 보존합니다.
- `GET /community/posts/{id}/likes/me`는 현재 요청 계정에 한해
  `{"likedByMe":true}` 또는 `{"likedByMe":false}`를 반환합니다.
  좋아요 수 조회와 추가·취소 API는 그대로입니다.
