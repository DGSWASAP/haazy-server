# 심부름 사진 계약

`errand-photos`는 최신 `develop`에 맞춘 `errand-flow`를 기반으로 한다. 신청·선정·정산은 [심부름 진행 계약](errand-flow.md)을 따른다. 이미 구현된 분실물·채팅 사진과 구분되는 심부름 게시글 첨부 기능이다. 운영 DB 적용·배포와 앱 실기기 검증은 별도로 진행한다.

## 등록과 실패 복구

1. 기존 JSON `POST /api/errands`로 글을 등록하고 반환된 숫자 글 ID를 보관한다. 이때 보상 포인트가 확보된다.
2. `POST /api/errands/{errandId}/photos`에 사진을 한 장씩 첨부한다. 필수 multipart 필드는 `image`와 `requestId`(UUID)다. 작성자는 JWT에서 결정한다.
3. 사진마다 새 UUID를 만들고 응답 유실·네트워크 장애 때 **같은 사진·같은 UUID**로 재시도한다. 글 등록을 다시 호출하지 않는다.
4. 성공 결과는 업로드 응답과 글의 `photos`로 확인한다. 실패한 업로드는 사진 바이트·메타데이터·재시도 키를 모두 롤백한다. 글은 남으며 `photos: []`일 수 있다. 모집 중인 글을 삭제하면 사진도 함께 삭제되고 보관액이 해제된다.

모든 API와 사진 URL에 Bearer JWT가 필요하다. URL에 토큰을 넣지 않는다. ADMIN도 다른 작성자의 사진을 수정할 수 없다.

| 메서드·경로 | 성공 | 규칙 |
| --- | --- | --- |
| POST `/api/errands/{errandId}/photos` | 201 + Location + 메타데이터 | 모집 중인 글 작성자의 첨부 |
| GET `/api/errands/{errandId}/photos/{photoId}` | 200, image/jpeg | 로그인 회원의 조회 |
| DELETE 같은 사진 경로 | 204, 본문 없음 | 모집 중인 글 작성자의 삭제 |

신규 첨부·삭제는 기존 글 수정 규칙과 같이 `status = MATCHING`에서만 가능하다. 선정 이후 진행·완료 대기·취소 대기·운영자 검토·완료·취소 상태의 사진은 읽기 전용이다. 이미 성공한 같은 업로드의 재시도는 선정 이후에도 기존 ID를 반환한다. 이미 삭제한 사진의 삭제 재시도도 상태 전이 후 `204`다. 이 재시도들은 내용을 변경하지 않는다.

## 형식·저장·동시 처리

- 글당 활성 사진 최대 **5장**. 삭제한 사진은 활성 개수에서 제외한다.
- 원본 **JPEG/PNG**, 한 장 최대 **5MiB**, 최대 **2000만 화소**. 확장자·클라이언트 Content-Type 대신 실제 디코딩으로 검사한다.
- 기존 공통 이미지 처리기로 최대 변 **2048px JPEG**로 변환한다. EXIF 방향을 반영하고 EXIF/GPS 등 원본 메타데이터를 제거한다. 원본 파일명은 저장 경로나 응답 파일명으로 사용하지 않는다.
- 사진 바이트와 메타데이터는 같은 DB 트랜잭션으로 저장한다. 외부 파일 저장소에 고아 파일이 생기지 않는다.
- 같은 글의 동일 UUID·정제된 이미지 해시는 같은 ID를 반환한다. 다른 사진이면 `409 ERRAND_PHOTO_REQUEST_CONFLICT`다. 서로 다른 글의 UUID는 독립적이다.
- 삭제 시 바이트를 제거하고 업로드 UUID·해시·최초 메타데이터·삭제 시각을 글이 존재하는 동안 유지한다. 삭제한 UUID의 업로드 재전송은 `409`이며 복원하지 않는다. 새 사진은 새 UUID를 사용한다.
- 글 삭제 시 활성 사진과 삭제 기록 모두 FK `ON DELETE CASCADE`로 삭제한다. 기존 포인트 보관 감사 기록은 유지한다.
- 업로드·조회·삭제 응답은 `Cache-Control: no-store`다.

디코딩은 작성자 확인 후 DB 쓰기 트랜잭션 밖에서 수행한다. 저장 직전 `READ_COMMITTED` 트랜잭션에서 심부름 행을 잠그고 작성자·현재 상태·중복 키·개수 제한을 재확인한다. 선정·취소·글 삭제도 같은 행을 잠그므로 디코딩 중 선정되거나 삭제된 글에 늦게 첨부되지 않는다. 사진 동작 자체는 보관액·원장·심부름 상태를 바꾸지 않는다.

## 응답과 목록

업로드 응답 예시:

```json
{
  "id": 12,
  "requestId": "ad55823e-2b15-4c49-a2cc-a7ea617f422b",
  "url": "/api/errands/21/photos/12",
  "contentType": "image/jpeg",
  "byteSize": 18640,
  "width": 1200,
  "height": 800,
  "createdAt": "2026-11-10T12:00:00"
}
```

동일 메타데이터를 다음 응답의 각 글에 `photos` 배열로 제공한다. 사진이 없으면 `[]`이며 삭제한 사진은 제외한다. 생성 시각·ID 오름차순이며 바이너리·해시·원본 파일명·개인정보는 포함하지 않는다.

- `GET /api/errands`: 전체 목록·검색·카테고리 필터
- `GET /api/errands/{errandId}`: 상세
- `GET /api/errands/me`: 본인 작성 목록
- `GET /api/errands/me/history`: 본인이 요청자 또는 수행자인 내역
- `GET /api/users/{userId}/profile`: `recruitingErrands.content`의 모집 중 심부름

페이지별 한 번의 메타데이터 전용 쿼리를 사용하며, 글마다 재조회하거나 사진 바이트를 읽지 않는다. 빈 페이지는 사진 쿼리 없이 반환한다. 공개 프로필의 개인정보 제외·페이지·집계 기준은 유지한다.

## 오류

오류는 공통 `ErrorResponse`의 `status`, `code`, `message`, `path`, `timestamp`를 포함한다.

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_FAILED | 필수 multipart 필드 누락·잘못된 UUID |
| 400 | INVALID_IMAGE | 빈 파일·손상·미지원 형식·화소 제한 초과 |
| 400 | ERRAND_NOT_EDITABLE | 모집 중이 아닌 글의 신규 첨부·활성 사진 삭제 |
| 401 | UNAUTHORIZED | JWT 없음·무효·만료 |
| 403 | ERRAND_ACCESS_DENIED | 작성자가 아닌 회원의 첨부·삭제 |
| 404 | ERRAND_NOT_FOUND | 첨부·삭제 대상 글 없음 |
| 404 | ERRAND_PHOTO_NOT_FOUND | 해당 글의 사진 없음 또는 삭제된 사진 조회 |
| 409 | ERRAND_PHOTO_LIMIT_EXCEEDED | 활성 사진 5장 제한 초과 |
| 409 | ERRAND_PHOTO_REQUEST_CONFLICT | 동일 UUID의 다른 사진 또는 삭제된 업로드 재전송 |
| 413 | IMAGE_TOO_LARGE | 사진·요청 용량 초과 |
| 415 | UNSUPPORTED_MEDIA_TYPE | 업로드 요청이 multipart/form-data가 아님 |

다른 글의 사진 ID를 경로에 섞으면 `404`다. 삭제 재시도는 글이 존재하고 작성자가 일치할 때 `204`이며 글까지 삭제됐다면 `404`다. 예를 들어 5장 초과 오류는 다음과 같다.

```json
{"status":409,"code":"ERRAND_PHOTO_LIMIT_EXCEEDED","message":"심부름 사진은 게시글당 최대 5장까지 첨부할 수 있습니다.","path":"/api/errands/21/photos","timestamp":"2026-11-10T12:00:00"}
```

## 배포와 검증

기존 프로필·포인트 보관 마이그레이션과 `docs/sql/errand-flow.sql` 뒤에 **`docs/sql/errand-photos.sql`을 배포 전에 적용**하고 `JPA_DDL_AUTO=validate`로 시작한다. `errand_photos` 테이블, 글 FK·중복 키·활성 조회 인덱스·크기/치수/삭제 상태 제약을 만든다. 반복 실행 가능하며 기존 글·보관액·원장을 변경하지 않는다.

통합 테스트는 권한, 이미지 변환, 모든 목록·공개 프로필 연결, 중복·동시 업로드와 5장 제한, 삭제 후 재시도, 선정 이후 읽기 전용, 저장 실패 롤백, 디코딩 중 선정·글 삭제 경합과 OpenAPI를 검사한다. SQL 테스트는 반복 실행·기존 상태 보존·제약·cascade를 확인한다. 공통 이미지 처리기의 EXIF·화소 제한 검사도 전체 테스트에 포함된다. 테스트 DB는 H2 MariaDB 모드이며 실제 MariaDB와 앱 실기기 검증을 대신하지 않는다.

생성 OpenAPI는 `build/api-docs/haazy-errand-photos.json`이다. 기본 Swagger가 `main` 배포를 바라보는 경우 브랜치 업로드만으로 운영 Swagger가 바뀌지 않는다.

```sh
./gradlew test --tests 'com.haazy.org.backend.errand.ErrandPhoto*'
```
