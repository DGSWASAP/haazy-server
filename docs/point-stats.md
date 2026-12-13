# 통계·잔액과 심부름 포인트 보관

프론트 전달 문서의 통계·잔액 계약과, 사용자가 함께 요청한 포인트 보관 기반을 구현한다. `point-stats`는 `profile-details` 변경을 이어받은 브랜치다. 현재 운영 서버의 반영 상태를 뜻하지 않는다.

## 거래 내역 시각

신규 가입 보상, 관리자 충전, 심부름 정산 양쪽, 탈퇴 소멸은 모두 거래가 발생한 순간을
`Asia/Seoul`의 현지 시각으로 바꿔 마이크로초 단위로 기록한다. 같은 지급의 가입 이력과
탈퇴 소멸 영수증도 해당 원장 행과 같은 시각을 사용한다. JVM 기본 시간대와 무관하다.

`GET /api/points/me/transactions`의 `createdAt`은 기존과 같은 오프셋 없는 날짜·시간 문자열이다.
정렬은 `createdAt` 내림차순, 같은 시각이면 `id` 내림차순이다. 잔액과 보관금 계산은 바뀌지 않는다.
과거 저장값은 변환하지 않는다. 과거에는 UTC와 JVM 기본 시각이 혼용됐으므로 당시의 실제 발생 순서는
이 열만으로 확정할 수 없다. 기존 SQL의 가입 이력 미확인 표시(`HISTORY_UNKNOWN`)는 지급 거래가 아니다.

## 본인 통계 API

`GET /api/points/me/summary` — Bearer JWT 필수. 사용자 ID는 JWT에서 결정하며 다른 ID를 쿼리로 보내도 조회 대상이 바뀌지 않는다. 응답은 `200`, `Cache-Control: no-store`다. 페이지 구분 없이 전체 데이터를 집계한다.

```json
{
  "confirmedBalance": 5000,
  "reservedPoints": 1200,
  "availableBalance": 3800,
  "pendingRewardPoints": 0,
  "balanceConsistent": true,
  "pendingRewardPointsKnown": true,
  "completedErrandCount": 2,
  "communityPostCount": 3,
  "unfundedRequestedErrandCount": 0,
  "unfundedAssignedErrandCount": 0
}
```

| 필드 | 기준 |
| --- | --- |
| confirmedBalance | 본인의 전체 확정 포인트 거래 합계. 일부 거래 페이지를 합산하지 않는다 |
| reservedPoints | 본인이 요청한 심부름의 `RESERVED` 보관액 합계 |
| availableBalance | `confirmedBalance - reservedPoints`. 음수 또는 계산 범위 초과면 `null`, `balanceConsistent: false` |
| pendingRewardPoints | 본인이 수행자로 선정된 `RESERVED` 보관액 합계. 확정 잔액에 아직 포함되지 않음 |
| pendingRewardPointsKnown | 보관 기록 없는 유료 수행 건이 없으면 `true` |
| completedErrandCount | 본인이 수행자이며 `COMPLETED`인 심부름 수. 요청자로만 참여한 건·진행·취소 건 제외 |
| communityPostCount | 현재 존재하는 본인 커뮤니티 글 수. 댓글·심부름·분실물 제외 |
| unfundedRequestedErrandCount | 보관 기록 없이 남아 있는 본인의 유료 요청 수 |
| unfundedAssignedErrandCount | 본인이 수행자이지만 보관 기록이 없는 유료 진행 건 수 |

금액은 모두 정수 P, 64비트 범위다. 정상적인 새 계정에 원장·보관·활동 기록이 없으면 모두 0이다. 기존 `/api/users/me`와 공개 프로필의 `pointBalance`는 호환성을 위해 전체 확정 잔액을 유지한다. 사용 가능액을 표시할 때는 새 API의 `availableBalance`를 사용한다.

원장·보관액·활동 집계를 한 SQL 문장에서 조회하므로 정산의 일부만 읽어 잔액을 만들지 않는다. 운영 DB는 트랜잭션을 지원하는 InnoDB를 전제로 한다.

## 미확인 과거 데이터

기존 코드로 작성한 심부름에는 보관 기록이 없다. 마이그레이션은 과거 요청자의 잔액을 자동 차감하거나 임의의 보관 기록을 만들지 않는다.

보관 기록이 없는 유료 수행 건이 있다면 `pendingRewardPoints`는 `null`, `pendingRewardPointsKnown`은 `false`다. 앱은 이 금액을 `—`로 표시해야 한다. 원장이 이미 보관액보다 적은 계정도 가용액을 0으로 꾸미지 않고 `availableBalance: null`, `balanceConsistent: false`로 반환한다.

보관되지 않은 기존 요청은 실제 보관액에 포함하지 않는다. `unfundedRequestedErrandCount`로 미확보 요청이 있음을 확인할 수 있다. 이 글의 보상 지급이 확보됐다는 뜻은 아니다. 해당 작성자가 모집 중 글을 수정하면 현재 보상액을 확보하며, 잔액이 부족하면 수정 전체가 거절된다. 과거 수행 건의 정산·이관은 실제 자료에 근거한 별도 처리가 필요하다.

## 등록·수정·삭제와 보관 연결

- `POST /api/errands`: 글 저장과 보상 전액 보관을 한 트랜잭션으로 처리한다. 사용 가능액이 부족하면 `409 INSUFFICIENT_POINTS`이며 글·보관 기록 모두 남기지 않는다. 보상 0P도 지원한다.
- `PATCH /api/errands/{id}`: 기존처럼 작성자의 `MATCHING` 글만 수정한다. 보상액이 바뀌면 기존 보관액을 제외하고 새 보관 가능액을 검사한다. 부족하면 글 내용과 기존 보관액 모두 유지한다.
- `DELETE /api/errands/{id}`: 작성자의 미시작 글을 삭제하면서 보관을 해제한다. 보관 단계에서 확정 원장을 차감하지 않았으므로 해제할 때 새 환급 포인트를 발행하지 않는다. 보관 기록 없는 과거 글도 임의 환급 없이 삭제한다.
- 수정·삭제의 작성자 검사는 유지한다. 본문의 `requesterId`로 타인의 잔액을 사용할 수 없다.
- 반복된 등록 요청은 기존 API와 같이 새 글을 만든다. 등록 POST 자체에 재시도 UUID 계약을 추가한 것은 아니다. 한 글의 보관·지급·해제는 해당 글 ID로 중복을 방지한다.

기존 회원에게 테스트용 포인트를 자동 지급하지 않는다. 가입 100P는 별도 항목이며 아직 이 작업에 포함되지 않는다.

## 내부 정산 기반과 다음 작업 범위

`ErrandPointHoldService`는 다음 심부름 흐름 구현에서 사용하는 내부 서비스이며, 선정·지급·취소용 HTTP API를 공개하지 않는다.

| 내부 작업 | 결과 |
| --- | --- |
| reserve / adjust | 요청자 보관액 확보·조정. `MATCHING` 글에만 허용 |
| assignPerformer | 보관된 글에 수행자 한 명 연결. 글은 `IN_PROGRESS`. 같은 수행자 재요청은 유지하며 다른 수행자로 중복 변경 불가 |
| settle | 보관 전액을 요청자 원장에서 차감하고 수행자 원장에 적립. 보관은 `SETTLED`, 글은 `COMPLETED`로 함께 확정 |
| release | 원장 적립 없이 보관 해제. 보관은 `RELEASED`, 글은 `CANCELLED`. 삭제 요청에서는 그 뒤 글을 삭제 |

같은 지급·해제 재시도는 기존 결과를 유지한다. 지급 후 해제 또는 해제 후 지급은 `409 POINT_HOLD_STATE_CONFLICT`다. 지급은 두 개의 원장 기록을 같은 트랜잭션으로 반영하며 새 포인트를 발행하지 않는다. 각 원장에는 `errand:{id}:debit`, `errand:{id}:credit` 고유 참조값을 기록한다. 정산 실패·외부 트랜잭션 롤백이면 두 원장·보관 상태·글 상태가 모두 되돌아간다.

`point-stats` 작업은 위 내부 기반까지 제공한다. 이를 이어받는 `errand-flow`에서는 신청·선정·완료 확인·상호 취소·48시간 검토와 관리자 판정 API를 연결한다. 해당 서비스가 역할과 현재 단계·합의·운영자 판정 조건을 검증한 뒤 내부 메서드를 호출한다. 연결 경로와 권한은 [심부름 진행 계약](errand-flow.md)을 따른다.

금전 변경은 심부름 행을 먼저 잠근 뒤 관련 회원을 ID 오름차순으로 잠근다. 모든 외부 호출 트랜잭션도 `READ_COMMITTED`를 명시해야 한다. 다른 격리 수준의 트랜잭션 안에서 호출하면 변경 전에 실패한다. 계정 잠금을 기다리는 동안 다른 요청이 사용한 포인트를 최신 상태로 확인하기 위한 규칙이다. 미래의 다른 포인트 차감 코드도 같은 계정 잠금과 가용액 검사를 사용해야 한다. 로컬 결제 시제품과의 통합은 이 작업에 포함하지 않는다.

관리자는 보관·지급 대기 중인 심부름 참여자를 삭제할 수 없으며 `409 USER_HAS_RESERVED_POINTS`를 받는다. 보관 기록은 글이 삭제되어도 해제 이력으로 남는다. 회원 탈퇴와 거래 기록 보관 기간 정책을 완성한 것은 아니다.

## 오류·OpenAPI

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_FAILED | 잘못된 글 입력·보상액 등 기존 검증 실패 |
| 401 | UNAUTHORIZED | 인증 없음·무효·만료 |
| 403 | ERRAND_ACCESS_DENIED | 타인 글 변경 |
| 404 | USER_NOT_FOUND / ERRAND_NOT_FOUND | 대상 회원·글 없음 |
| 404 | POINT_HOLD_NOT_FOUND | 내부 처리 대상의 보관 기록 없음 |
| 409 | INSUFFICIENT_POINTS | 새 보상을 확보할 사용 가능 포인트 부족 |
| 409 | POINT_HOLD_STATE_CONFLICT | 지급·해제 상태 충돌 또는 보관 무결성 문제 |
| 409 | USER_HAS_RESERVED_POINTS | 보관·지급 대기 중인 회원 삭제 시도 |

오류는 기존 `ErrorResponse`의 `timestamp`, `status`, `code`, `message`, `path` 형식이다. 메시지보다 HTTP 상태와 `code`로 분기한다. 새 통계 조회에는 페이지나 회원 ID 입력이 없으며 회원별 조회 범위는 JWT로 결정한다.

Swagger에 통계 경로·응답·인증·오류를 추가하고, 심부름 등록·수정의 보관 동작과 409 오류를 반영한다. `price` 단위 설명도 원에서 P로 맞춘다. 실제 생성된 명세는 통합 테스트 후 `build/api-docs/haazy-point-summary.json`에 기록한다.

## DB 적용·검증

1. 기본 `point-transactions.sql` 및 앞선 프로필 마이그레이션이 적용된 환경에 `docs/sql/point-holds.sql`을 적용한다.
2. 원장에 nullable 고유 `reference_key`를 추가하고 `errand_point_holds` 테이블·인덱스·금액 및 상태 제약을 만든다. 기존 원장·심부름을 자동 변경하지 않는다.
3. 애플리케이션을 기존과 같이 `JPA_DDL_AUTO=validate`로 시작해 스키마 일치를 확인한다. 운영 DB 실행과 배포는 이번 작업에서 수행하지 않는다.

테스트는 실제 컨트롤러·서비스·JPA·H2 MariaDB 모드로 정상·빈 계정·인증·타인 접근·잔액 부족·큰 잔액·가격 조정·삭제·중복 정산·동시 등록·상호 정산·지급/해제 경합·롤백·과거 미확보 데이터·회원 삭제 제한·읽기 일관성을 검사한다. 마이그레이션은 재실행과 기존 원장 보존을 검사한다. 실제 MariaDB 서버 및 앱 실기기 연결 검증은 별도다.

```sh
./gradlew test --tests 'com.haazy.org.backend.point.*' --tests 'com.haazy.org.backend.errand.*'
```
