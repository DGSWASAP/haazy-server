# 분실물 완료 처리와 사진 첨부

이 문서는 `lost-item-photos` 브랜치의 서버 계약이다. 배포 전 변경이며 현재 main에 배포된 Swagger와는 다르다. 이 기능은 포인트를 발행하거나 이전하지 않는다.

## 공통 규칙

- 모든 API에 `Authorization: Bearer <accessToken>`이 필요하다. 조회는 로그인한 사용자에게 허용하며 변경은 게시글 작성자만 할 수 있다. 관리자도 다른 작성자의 글을 완료하거나 사진을 변경할 수 없다.
- 응답의 날짜·시각은 기존 게시글과 같은 서버 로컬 날짜·시각 형식이다. DB 저장 정밀도는 마이크로초다.
- 기존 JSON 게시글 작성·수정 요청 형식을 유지한다. 서버가 발급한 글 `id`로 사진을 따로 첨부한다.
- `PATCH /lost/items/{id}`에서 `occurredTime`과 `characteristics`를 생략하거나 `null`로 보내면 각각 기존 값이 지워진다. 특징은 앞뒤 공백을 제거하며 공백만 보내도 지워진다. 값을 유지하려면 현재 값을 함께 보낸다. 유형, 카테고리, 제목, 본문, 장소, 날짜는 수정할 때도 필수다.
- `GET /lost/items`는 페이지별 배열이다. `page`는 0부터, `size`는 기본 20이며 1~100을 허용한다. [마지막 페이지 판정](pagination.md)에 따라 다음 페이지를 조회한다. `createdAt` 내림차순, 같은 시각이면 `id` 내림차순이다. 사진은 `createdAt`, `id` 오름차순이다. 빈 목록과 사진 없는 글은 각각 `[]`, `photos: []`다.

## 작성자 완료 처리

`PATCH /lost/items/{id}/complete` — 요청 본문 없이 호출한다. 성공하면 `200`과 전체 게시글을 반환한다.

| 유형 | 완료 전 상태 | 완료 상태 | 표시 문구 |
| --- | --- | --- | --- |
| LOST | SEARCHING / MATCHED | COMPLETED | 찾았어요 |
| FOUND | KEEPING / MATCHED | COMPLETED | 반환 완료 |

`CLOSED`는 완료할 수 없으며 `409 LOST_ITEM_STATE_CONFLICT`를 반환한다. 이미 `COMPLETED`면 성공 응답을 다시 반환하며 최초 `completedAt`과 `updatedAt`을 바꾸지 않는다. 동시 완료 요청도 한 번만 반영한다. 과거 데이터가 이미 완료 상태이고 완료 시각이 없으면 `completedAt`은 `null`로 남긴다. 없는 과거 시각을 새로 만들지 않는다.

완료·종료 후에는 내용·사진 수정과 삭제가 가능하다. 다만 LOST/FOUND 유형 변경은 `409 LOST_ITEM_STATE_CONFLICT`다. 완료 취소 API는 제공하지 않는다.

게시글 작성·목록·상세·수정·완료 응답에 다음 필드가 추가된다. 기존 필드는 그대로 유지한다.

```json
{
  "id": 42,
  "authorId": 7,
  "categoryId": 9,
  "type": "LOST",
  "status": "COMPLETED",
  "title": "검은색 지갑을 찾습니다",
  "content": "본관에서 분실했습니다.",
  "location": "본관 1층",
  "occurredDate": "2026-11-07",
  "occurredTime": "15:30:00",
  "characteristics": null,
  "createdAt": "2026-11-07T16:00:00",
  "updatedAt": "2026-11-08T12:00:00",
  "completedAt": "2026-11-08T12:00:00",
  "statusLabel": "찾았어요",
  "photos": []
}
```

미완료 글의 `completedAt`은 `null`이다. 다른 표시 문구는 SEARCHING `찾는 중`, KEEPING `보관 중`, MATCHED `전달 협의 중`, CLOSED `종료`다.

## 사진 연결 순서

1. `POST /lost/items`의 기존 JSON 요청으로 글을 만든다.
2. 사진 한 장마다 새 UUID를 만들어 `requestId`로 보관한다.
3. 아래 multipart 요청으로 한 장씩 첨부한다. 전송 실패·응답 유실 때는 같은 사진과 같은 UUID로 재시도한다.
4. 새로 들어오거나 수정된 글을 조회하여 `photos`를 표시한다. 첨부 실패 시 글은 유지되며 성공한 사진도 유지된다. 취소하려면 사진 삭제 또는 게시글 삭제 API를 호출한다.

`POST /lost/items/{itemId}/photos`

| multipart 필드 | 필수 | 형식 |
| --- | --- | --- |
| requestId | 예 | UUID 문자열. 새 사진마다 새 값, 재시도에는 기존 값 |
| image | 예 | JPEG 또는 PNG 한 장 |

파일 이름과 클라이언트의 Content-Type을 신뢰하지 않고 실제 사진을 검사한다. 원본은 **5MiB(5,242,880바이트) 이하, 2,000만 화소 이하**이며 글당 활성 사진은 **최대 5장**이다. HEIC·GIF·SVG 등은 지원하지 않는다. multipart 요청 전체 제한은 기존 설정인 6MiB다.

서버는 최대 변 2048px의 JPEG로 변환하며 작은 사진은 확대하지 않는다. JPEG의 EXIF 방향 정보를 먼저 적용해 휴대폰 사진이 돌아가지 않게 한다. 투명 배경은 흰색으로 합성하고 EXIF/GPS 등 원본 메타데이터와 파일 이름은 저장하지 않는다. 출력 JPEG에도 5MiB 제한을 적용한다.

성공·동일 업로드 재시도 모두 `201`, `Location` 헤더와 다음 메타데이터를 반환한다. 예시 수치는 설명용이다.

```json
{
  "id": 101,
  "requestId": "ad4aba01-1329-46d4-b1e0-7bc09446b5e7",
  "url": "/lost/items/42/photos/101",
  "contentType": "image/jpeg",
  "byteSize": 182300,
  "width": 2048,
  "height": 1536,
  "createdAt": "2026-11-08T11:40:00"
}
```

같은 게시글에서 같은 `requestId`와 정제된 사진의 SHA-256이 같으면 같은 `id`와 최초 생성 시각을 반환한다. 다르면 `409 LOST_PHOTO_REQUEST_CONFLICT`다. 다른 내용으로 다시 올리려면 새 UUID를 사용한다. 5장에 도달했어도 기존 업로드 재시도는 성공한다. 동시 요청에도 새 사진은 5장을 넘지 않는다.

사진 메타데이터는 게시글 응답의 `photos` 배열에도 포함된다. 배열에는 사진 바이트·내부 해시·삭제 기록이 포함되지 않는다.

## 사진 조회·삭제

`GET /lost/items/{itemId}/photos/{photoId}`는 로그인한 사용자에게 `200 image/jpeg` 바이트를 반환한다. `url`은 서버 기준 상대 경로이므로 앱의 API 주소와 결합하고 Bearer 헤더를 붙인다. 인증 헤더를 추가할 수 없는 이미지 컴포넌트는 인증된 요청으로 바이트를 먼저 받아 표시한다. 응답에는 `Cache-Control: no-store`가 설정된다.

`DELETE /lost/items/{itemId}/photos/{photoId}`는 작성자에게 `204`를 반환한다. 이미 삭제한 같은 사진의 삭제 재시도도 `204`다. 삭제한 사진은 즉시 목록에서 제외되고 조회는 `404 LOST_PHOTO_NOT_FOUND`가 된다. 다른 글의 사진 ID를 끼워 넣어도 `404`다.

삭제 시 사진 바이트를 비우고 재시도 방지용 요청 ID·해시·크기·치수·시각만 해당 글이 존재하는 동안 남긴다. 늦게 도착한 기존 업로드 재시도가 삭제한 사진을 복원하지 않도록 같은 UUID의 재업로드는 `409 LOST_PHOTO_REQUEST_CONFLICT`다. 삭제한 사진은 5장 제한에 포함하지 않는다. 게시글을 삭제하면 사진과 재시도 방지 기록을 FK cascade로 모두 삭제한다.

## 실패 응답

오류는 기존 공통 `ErrorResponse` 형식이다. 각 경로의 OpenAPI에 상태 코드와 스키마를 반영한다.

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_FAILED | 필수 필드 누락, 잘못된 UUID·경로 ID, 잘못된 multipart 요청 |
| 400 | INVALID_IMAGE | 빈 파일, 손상된 사진, JPEG/PNG가 아님, 2,000만 화소 초과 |
| 401 | UNAUTHORIZED | 인증 없음·무효·만료 |
| 403 | LOST_ITEM_ACCESS_DENIED | 작성자가 아닌 사용자의 완료·첨부·삭제 |
| 404 | LOST_ITEM_NOT_FOUND | 게시글 없음 |
| 404 | LOST_PHOTO_NOT_FOUND | 해당 글의 사진 없음·삭제됨 |
| 409 | LOST_ITEM_STATE_CONFLICT | 종료 글 완료 또는 완료·종료 후 유형 변경 |
| 409 | LOST_PHOTO_LIMIT_EXCEEDED | 활성 사진 5장 초과 |
| 409 | LOST_PHOTO_REQUEST_CONFLICT | 같은 UUID로 다른 사진 또는 삭제한 사진 재첨부 |
| 413 | IMAGE_TOO_LARGE | 원본·정제된 사진·전체 multipart 요청 용량 초과 |
| 415 | UNSUPPORTED_MEDIA_TYPE | 사진 첨부를 multipart/form-data로 보내지 않음 |

```json
{
  "timestamp": "2026-11-08T12:01:00",
  "status": 403,
  "code": "LOST_ITEM_ACCESS_DENIED",
  "message": "분실물 게시글 작성자만 수정하거나 삭제할 수 있습니다.",
  "path": "/lost/items/42/complete"
}
```

오류 메시지 문구보다 `status`와 `code`로 분기한다. 사진 조회는 게시글·사진이 없으면 `LOST_PHOTO_NOT_FOUND`다. 사진 변경은 게시글 존재와 작성자 권한을 먼저 확인하므로 없는 글에는 `LOST_ITEM_NOT_FOUND`가 우선한다.

## 저장 방식과 배포 순서

사진은 `lost_item_photos`의 `LONGBLOB`으로 저장한다. 별도 오브젝트 스토리지 설정이나 서버 디스크 경로 없이 사진과 메타데이터를 같은 트랜잭션으로 반영한다. 저장 실패 시 DB가 함께 되돌리므로 연결되지 않은 외부 파일이 남지 않는다. 목록·상세는 메타데이터만 일괄 조회하고 사진 바이트는 내려받을 때 읽는다. 변경 요청은 게시글 행을 잠가 첨부 개수·중복 요청·글 삭제와의 경합을 처리한다.

사진 때문에 DB 용량과 백업 크기가 증가한다. 글당 사진 바이트의 상한은 25MiB이며 사용자 수·사진 이용량이 커지면 오브젝트 스토리지로 옮기는 별도 작업이 필요하다.

1. 기존 분실물 테이블이 없는 환경은 먼저 `docs/sql/lost-items.sql`을 적용한다.
2. 새 버전을 시작하기 전에 `docs/sql/lost-item-photos.sql`을 MariaDB에 적용한다. `completed_at`과 사진 테이블·제약·인덱스를 추가한다. 기존 완료 상태와 과거 시각은 바꾸지 않는다.
3. 기존 배포와 동일하게 `JPA_DDL_AUTO=validate`로 시작해 스키마 일치를 확인한다. 애플리케이션이 운영 DB를 자동 변경하지 않는다.
4. 배포한 버전의 `/v3/api-docs/haazy`에서 완료 API·사진 API·추가 응답 필드를 확인한 뒤 앱을 연결한다.

이 작업에서는 운영 DB 적용이나 서버 배포를 수행하지 않는다.

## 검증

`LostItemLifecycleIntegrationTest`는 H2 MariaDB 모드의 실제 서비스·인증·HTTP 컨트롤러·JPA를 연결하여 작성자/타인/관리자 권한, LOST/FOUND 완료, 반복·동시 완료, 포인트 미지급, 이미지 정제·조회·삭제, 다른 글 사진 접근 차단, 재시도 충돌, 5장 제한, 동시 첨부, 글 삭제 경합, 오류 응답과 OpenAPI를 검사한다. 이는 MariaDB 서버에서의 실행 검증을 대체하지 않는다.

```sh
./gradlew test --tests 'com.haazy.org.backend.lost.*' --tests 'com.haazy.org.backend.ai.*' --tests 'com.haazy.org.backend.image.*' --tests 'com.haazy.org.backend.exception.*'
```

통합 테스트는 실제 생성된 OpenAPI를 `build/api-docs/haazy-lost-item-photos.json`에도 기록한다. 테스트에는 가짜 계정과 테스트용 JWT만 사용하며 운영 비밀번호·토큰은 기록하지 않는다.
