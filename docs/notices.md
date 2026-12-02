# 공지 게시판

관리자가 앱 안에서 공지를 작성하고, 로그인한 회원이 목록과 상세를 조회합니다.

## 적용 순서

1. 운영 DB에 `docs/sql/notices.sql`을 적용합니다. `JPA_DDL_AUTO=validate`라서 테이블이 없으면 앱이 시작되지 않습니다.
2. 앱을 배포합니다.

스크립트는 `CREATE TABLE IF NOT EXISTS`라서 재실행할 수 있습니다.

## API

| 메서드·경로 | 권한 | 설명 |
| --- | --- | --- |
| GET /api/notices | 회원 JWT | 목록. 최신순, `page`(0부터)·`size`(1~100, 기본 20). 본문은 포함하지 않음 |
| GET /api/notices/{id} | 회원 JWT | 상세 |
| POST /api/admin/notices | ADMIN | 작성. 201과 `Location: /api/notices/{id}` |
| PUT /api/admin/notices/{id} | ADMIN | 수정. 제목·본문을 모두 보냄 |
| DELETE /api/admin/notices/{id} | ADMIN | 삭제. 204 |

작성·수정 요청:

```json
{"title":"12월 서버 점검 안내","content":"12월 5일 02:00~04:00 서버 점검이 있습니다."}
```

목록 응답:

```json
{
  "content": [{"id": 3, "title": "12월 서버 점검 안내", "createdAt": "2026-12-01T08:00:00Z", "updatedAt": "2026-12-01T08:00:00Z"}],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "hasNext": false
}
```

상세 응답은 목록 항목에 `content`가 추가된 형태입니다. 시각은 UTC입니다.

## 규칙

- 제목은 100자, 본문은 5000자까지입니다. 앞뒤 공백은 제거해 저장하며, 공백뿐이면 `400 VALIDATION_FAILED`입니다.
- 관리자 API는 URL 권한(ADMIN) 확인 후 DB의 현재 등급을 다시 확인합니다. 등급이 내려간 계정은 이전 토큰으로 작성할 수 없습니다.
- 없는 공지는 `404 NOTICE_NOT_FOUND`입니다.
- 삭제는 복구할 수 없습니다.
- 응답에 작성한 관리자 정보는 포함하지 않습니다.

## 기존 공지 링크와의 관계

`GET /api/info/member`의 `notices`(외부 공지 URL, `APP_INFO_NOTICES_URL`)는 그대로 둡니다.
앱이 이 게시판을 쓰기로 하면 외부 링크 버튼은 제거하거나 숨기면 됩니다.

## 기본형에 포함하지 않은 것

상단 고정, 이미지 첨부, 새 공지 푸시 알림, 읽음 표시는 아직 없습니다.
