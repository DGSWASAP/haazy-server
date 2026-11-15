# 본인·공개 프로필 API

프론트 전달 문서 `backend-handoff.md`의 본인·공개 프로필 항목을 위한 계약이다. `profile-details` 브랜치에서 구현하며, 이 문서가 현재 운영 서버의 반영 여부를 뜻하지는 않는다.

## 접근 범위와 기본값

- 모든 요청에 `Authorization: Bearer <accessToken>`이 필요하다. 공개 프로필은 로그인한 다른 회원이 조회할 수 있는 범위다.
- 프로필 사진 파일은 앱에 포함한다. 서버는 `avatarId`로 `default`, `star`, `heart`, `clover` 중 하나만 저장한다. 이미지 업로드나 임의 URL 저장은 제공하지 않는다.
- 신규·기존 회원의 기본값은 `avatarId: "default"`, `introduction: ""`이다.
- 자기소개는 최대 500자이며 앞뒤 공백을 제거한다. 빈 문자열 또는 공백만 보내면 소개를 비운다. 소개는 일반 텍스트로 표시한다.
- 권한·잔액·집계는 서버가 계산한다. 응답의 권한 플래그는 화면 표시용이며 기존 관리자 API의 서버 권한 검사를 대체하지 않는다.
- 프로필 조회·수정 응답은 `Cache-Control: no-store`를 사용한다.

## 내 정보 조회·수정

`GET /api/users/me`는 기존 필드를 유지하면서 `avatarId`, `introduction`, `completedErrandCount`, `communityPostCount`, `permissions`를 추가한다.

```json
{
  "id": 7,
  "email": "member@example.com",
  "name": "회원 이름",
  "nickname": "별명",
  "grade": "BRONZE",
  "createdAt": "2026-11-01T12:00:00",
  "pointBalance": 4200,
  "avatarId": "star",
  "introduction": "안녕하세요!",
  "completedErrandCount": 2,
  "communityPostCount": 3,
  "permissions": {"canManageUsers": false, "canReviewErrands": false}
}
```

`permissions.canManageUsers`는 저장된 현재 등급이 `ADMIN`일 때만 `true`다. `errand-flow`에서는 같은 관리자 역할 표시인 `canReviewErrands`도 제공한다. 본인이 당사자인 사건의 판정 금지 같은 건별 제약은 심부름 진행 응답의 권한을 따른다. 등급·권한을 수정 요청으로 바꿀 수 없다.

`PATCH /api/users/me`는 기존 이름·닉네임 변경 형식과 호환된다. 네 필드 중 변경할 값만 보낸다. 성공하면 `200`과 최신 본인 프로필을 반환한다.

```json
{
  "avatarId": "clover",
  "introduction": "작은 심부름 도와드려요."
}
```

| 필드 | 규칙 |
| --- | --- |
| name | 선택, 최대 30자. 앞뒤 공백 제거, 빈 값·공백만 입력 불가 |
| nickname | 선택, 최대 30자. 앞뒤 공백 제거, 빈 값·공백만 입력 불가 |
| avatarId | 선택, 네 개 허용값 중 하나. 대소문자 구분 |
| introduction | 선택, 최대 500자. `""`로 삭제 가능 |

생략 또는 `null`은 현재 값 유지다. `{}`나 모든 수정값이 `null`인 요청은 `400 VALIDATION_FAILED`다. 이름이나 닉네임 없이 사진 ID·소개만 바꿀 수 있다. 잘못된 필드가 하나라도 있으면 전체 요청을 저장하지 않는다.

사용자 ID는 JWT에서 결정한다. 본문에 다른 회원의 `id`, 이메일, 등급, 권한, 잔액·집계를 넣어도 수정되지 않는다. 이 필드들만 보내면 유효한 수정값이 없으므로 `400`이다. 프로필 변경은 비밀번호·로그인 세션을 변경하지 않는다. 기존 비밀번호 변경 API의 세션 무효화 정책은 유지한다.

## 공개 프로필 조회

`GET /api/users/{userId}/profile?page=0&size=20`

로그인한 회원이 다른 회원 또는 본인 프로필을 조회할 수 있다. 응답은 별도 DTO로 제한하며 실명·이메일·연락처·비밀번호·소셜 식별자·보안 버전·세션 정보는 포함하지 않는다.

```json
{
  "id": 7,
  "nickname": "별명",
  "grade": "BRONZE",
  "avatarId": "star",
  "introduction": "안녕하세요!",
  "pointBalance": 4200,
  "completedErrandCount": 2,
  "communityPostCount": 3,
  "recruitingErrands": {
    "content": [
      {
        "id": 21,
        "categoryId": 1,
        "title": "도서관에 책 반납 부탁해요",
        "content": "점심시간에 부탁드립니다.",
        "price": 100,
        "status": "MATCHING",
        "createdAt": "2026-11-09T12:00:00",
        "photos": []
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1,
    "hasNext": false
  }
}
```

활동과 잔액은 다음 기준으로 전체 데이터를 집계한다.

| 필드 | 집계 기준 |
| --- | --- |
| pointBalance | 해당 회원의 전체 포인트 거래 금액 합계. 거래가 없으면 0 |
| completedErrandCount | `performer_id`가 해당 회원이고 `status = COMPLETED`인 심부름 수. 요청자로만 참여한 건·진행 중·취소 건 제외 |
| communityPostCount | 현재 존재하는 해당 회원의 커뮤니티 글 수. 삭제한 글·댓글·심부름·분실물 글 제외 |
| recruitingErrands | 해당 회원이 요청자이며 `status = MATCHING`인 심부름만 조회 |

현재 완료된 수행 기록이 없으면 `completedErrandCount`는 실제 DB 기준 0이다. 전체 심부름 이력 수를 완료 수행 건수로 대신 사용하지 않는다. `pointBalance`는 확정 원장 합계이며 보관액·지급 대기액을 구분한 값이 아니다. `point-stats` 변경에서는 별도 `GET /api/points/me/summary`로 보관액·가용액·지급 대기액을 제공한다. 자세한 계약과 아직 남은 심부름 승인 흐름은 [통계·포인트 보관 문서](point-stats.md)를 따른다.

`page`는 0부터 시작하고 기본 0, `size`는 기본 20·최소 1·최대 100이다. 모집 중 심부름을 `createdAt` 내림차순, 같은 시각이면 `id` 내림차순으로 정렬한다. 페이지 조건은 심부름 목록에만 적용하며 프로필의 전체 집계에는 영향을 주지 않는다. 마지막 페이지 뒤를 요청하면 빈 `content`와 실제 전체 개수를 반환한다. 각 심부름의 `photos`에는 활성 사진 메타데이터가 생성 시각·ID 오름차순으로 들어가며, 없으면 `[]`다. 사진 조회에도 Bearer 헤더를 사용한다. [심부름 사진 계약](errand-photos.md)을 따른다.

모집 중인 글이 없으면 `content: []`, `totalElements: 0`, `totalPages: 0`, `hasNext: false`다. 소개가 없으면 `introduction: ""`다.

## 오류와 권한

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_FAILED | 수정값 없음, 잘못된 이미지 ID·필드 길이·사용자 ID·페이지 조건 |
| 401 | UNAUTHORIZED | 인증 없음·무효·만료·폐기된 세션 |
| 404 | USER_NOT_FOUND | 대상 회원이 없음 |
| 405 | METHOD_NOT_ALLOWED | 공개 조회 주소에 PATCH 등 지원하지 않는 메서드 사용 |

```json
{
  "timestamp": "2026-11-09T12:00:00",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "message": "요청 값이 올바르지 않습니다.",
  "path": "/api/users/7/profile"
}
```

메시지 문구보다 HTTP 상태와 `code`로 분기한다. 공개 프로필 조회에는 회원 간 `403` 제한이 없으며 로그인한 다른 회원의 조회가 허용된다. 관리자 기능의 `403` 검사는 기존 `/auth/admin/**`에서 유지한다. 본인 정보는 `/me`로만 수정하며 다른 회원 프로필 수정 API는 제공하지 않는다.

## DB 변경과 검증

배포 전 MariaDB에 `docs/sql/user-profile-details.sql`을 적용한다. 회원 테이블에 기본값을 가진 두 컬럼과 집계·모집 목록 조회용 인덱스를 추가한다. 기존 회원의 이메일·실명·등급·인증정보는 유지한다. 기존 소개나 이미지 값을 덮어쓰지 않으며 재실행할 수 있다. 애플리케이션은 기존과 같이 `JPA_DDL_AUTO=validate`로 스키마를 검사한다.

운영 DB 적용·배포·커밋·푸시는 이 구현 작업에서 수행하지 않는다.

검증 대상은 신규 기본값·기존 클라이언트 호환, 각 이미지 ID, 소개 삭제·길이 제한, 본문 위조 차단, 공개 응답의 필드 제한, 권한 표시, 정확한 전체 집계, 모집 글 필터·페이지·정렬, 동시 수정, 세션 유지, 오류 응답과 실제 생성된 OpenAPI다. 마이그레이션 테스트는 H2 MariaDB 모드에서 기존 계정 보존과 재실행을 검사하며 실제 MariaDB 운영 검증을 대체하지 않는다.

```sh
./gradlew test --tests 'com.haazy.org.backend.user.controller.UserProfile*' --tests 'com.haazy.org.backend.user.service.UserProfileServiceTest' --tests 'com.haazy.org.backend.user.repository.UserProfileMigrationTest'
```

통합 테스트가 생성한 OpenAPI는 `build/api-docs/haazy-user-profiles.json`에서 확인할 수 있다. 최종 배포한 서버의 명세에도 동일한 경로·요청·응답·권한·오류가 보이는지 확인한 후 앱을 연결한다.
