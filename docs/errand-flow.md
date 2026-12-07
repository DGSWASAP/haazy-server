# 심부름 신청·완료·취소와 운영자 검토

프론트 전달 문서의 심부름·포인트 흐름을 연결한다. `errand-flow`는 최신 `develop`의 프로필·포인트 보관 기능을 기반으로 한다. 이 문서는 코드 계약이며 운영 배포 완료를 뜻하지 않는다.

## 공통 규칙

- 모든 API는 Bearer JWT가 필요하다. 당사자와 관리자는 서버의 회원 ID·역할로 판별하며 본문에 담은 사용자 ID나 권한은 신뢰하지 않는다.
- 돈은 새로 발행하지 않는다. 완료 시 요청자가 보관한 전액을 수행자에게 이전하고, 취소 시 원장에 새 환급을 만들지 않고 보관을 해제한다.
- 기존 글의 `status`는 `MATCHING`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`를 유지한다. 완료·취소 대기와 검토 상태는 당사자 전용 `GET /api/errands/{id}/workflow`의 `workflowStatus`로 확인한다.
- 응답은 JSON이며 `Cache-Control: no-store`다. 이 문서의 쓰기 API는 신규 생성과 재시도 모두 성공 시 `200`을 반환한다.
- 요청 시각은 UTC ISO 8601이며 DB 정밀도는 마이크로초다. 선정 후 완료·취소 요청의 기한은 최초 요청 시각부터 정확히 48시간이다.
- `requestId`는 클라이언트가 새 동작마다 만든 UUID이며 재전송 때 재사용한다. 경로의 숫자 `actionId`는 응답 `currentAction.id`로, UUID와 다른 값이다.

## 신청·철회·선정

| 메서드·경로 | 권한·결과 |
| --- | --- |
| POST `/api/errands/{id}/applications` | 작성자 외 회원이 모집 중인 글에 신청 |
| POST `/api/errands/{id}/applications/{applicationId}/withdraw` | 신청자가 선정 전 신청 철회 |
| GET `/api/errands/{id}/applications` | 작성자만 전체 신청 이력 조회 |
| GET `/api/errands/me/applications` | JWT 본인의 신청 이력 조회 |
| POST `/api/errands/{id}/applications/{applicationId}/select` | 작성자가 신청자 한 명 선정 |

신청 본문:

```json
{"requestId":"3200142e-f010-4a6c-8120-bc6cc3520542","message":"도와드릴 수 있어요."}
```

`message`는 선택·최대 500자다. 같은 회원에게 활성 신청이 있으면 중복 신청을 만들지 않고 기존 결과를 반환한다. 다른 UUID로 중복 전송해도 그 키를 기존 결과에 연결한다. 철회 후 새 UUID로 재신청할 수 있지만, 철회 전 사용한 키를 뒤늦게 재전송하면 이전 철회 결과를 유지한다.

신청 상태는 `APPLIED`, `WITHDRAWN`, `SELECTED`, `REJECTED`다. 선정하면 글은 `IN_PROGRESS`, 보관 기록에는 수행자를 연결하며 나머지 대기 신청은 `REJECTED`로 바뀐다. 동시 선정에서도 한 명만 확정된다. 같은 선정의 재시도는 현재 흐름을 반환한다. 선정된 신청은 철회할 수 없으며 취소 합의 절차를 사용한다.

신청 응답에는 신청 ID·글 ID/제목·신청자 ID·닉네임·기본 이미지 ID·신청 상태·메시지·시각이 있다. 실명·이메일·연락처는 포함하지 않는다. 신청자가 삭제됐으면 `applicantAvailable: false`이며 선정할 수 없다.

모든 목록은 `page` 기본 0, `size` 기본 20·최소 1·최대 100이다. 응답 형식은 `content`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`다. 빈 목록은 `content: []`다. 작성자 신청자 목록은 생성 시각·ID 오름차순, 본인 신청 이력은 내림차순이다. 미시작 글을 기존 삭제 API로 삭제하면 신청·재시도 키도 삭제된다. 완료·취소된 글은 기존 수정·삭제 규칙상 삭제할 수 없다.

## 무작위 매칭

| 메서드·경로 | 권한·결과 |
| --- | --- |
| POST `/api/errands/{id}/random-match` | 작성자만 호출. 신청자 중 한 명을 같은 확률로 선정 |

요청 본문은 없다. 후보는 수동 선정과 같은 조건을 따른다. 해당 글의 `APPLIED` 신청 중 작성자 본인, 탈퇴 회원, 작성자와 어느 쪽으로든 차단 관계인 회원을 뺀다. 선정 후 처리도 수동 선정과 같다. 보관 기록에 수행자를 연결하고, 글을 `IN_PROGRESS`로 바꾸고, 뽑힌 신청은 `SELECTED`, 나머지 대기 신청은 `REJECTED`로 바꾸며 선정 알림을 보낸다. 새 테이블·컬럼은 없다.

글 행 잠금으로 동시 요청 중 한 건만 수행자를 배정한다. 후보를 고르기 전에 작성자와 신청자 계정을 잠가, 요청 처리 중에 생긴 차단도 후보에서 뺀다. 이미 수행자가 있으면(수동 선정 포함) 새로 배정하지 않고 기존 결과를 `newlyMatched: false`로 반환한다. 이때 수동 선정 재요청과 같이 48시간이 지난 완료·취소 요청은 검토(`UNDER_REVIEW`)로 넘긴다.

성공 `200`:

```json
{"errandId":12,"performerId":34,"nickname":"성실한도우미","status":"IN_PROGRESS","workflowStatus":"IN_PROGRESS","newlyMatched":true}
```

| 상황 | 상태·`code` |
| --- | --- |
| 새로 매칭 / 이미 매칭됨 | `200`, `newlyMatched` true / false |
| 로그인 안 함 | `401` |
| 작성자가 아님(관리자 포함) | `403` `ERRAND_ACCESS_DENIED` |
| 글 없음 | `404` `ERRAND_NOT_FOUND` |
| 보관 기록 없는 과거 글 | `404` `POINT_HOLD_NOT_FOUND` |
| 후보 없음(글은 `MATCHING` 유지) | `409` `ERRAND_NO_MATCH_CANDIDATE` |
| 수행자 없이 취소된 글 | `409` `ERRAND_STATE_CONFLICT` |
| 작성자 계정이 탈퇴 상태(정상 흐름에서는 탈퇴가 막혀 생기지 않음, 글은 `MATCHING` 유지) | `409` `ERRAND_STATE_CONFLICT` |

후보 없음 응답 예:

```json
{"timestamp":"2026-11-19T10:00:00","status":409,"code":"ERRAND_NO_MATCH_CANDIDATE","message":"매칭할 수 있는 신청자가 없습니다.","path":"/api/errands/12/random-match"}
```

프론트는 HTTP 상태가 아니라 `code`로 후보 없음(`ERRAND_NO_MATCH_CANDIDATE`)과 권한 오류(`ERRAND_ACCESS_DENIED`)를 구분한다.

## 완료 요청과 최종 확인

1. 선정된 수행자가 `POST /api/errands/{id}/completion-requests`를 호출한다.
2. `workflowStatus`는 `COMPLETION_PENDING`이며 보상은 계속 보관한다.
3. 요청자가 `POST /api/errands/{id}/actions/{actionId}/respond`에 `AGREE`를 보내면 글 완료와 보상 전액 이전을 함께 확정한다.
4. 이견이 있으면 `DISAGREE`와 사유를 보내 검토로 이관한다.

완료 요청 본문:

```json
{"requestId":"ad55823e-2b15-4c49-a2cc-a7ea617f422b","reason":"부탁하신 일을 마쳤습니다."}
```

`reason`은 선택·최대 1000자다. 대기 중 같은 수행자가 반복 요청하면 UUID가 달라도 최초 `requestedAt`, `deadlineAt`, 사유를 유지한다.

확인 본문:

```json
{"decision":"AGREE","reason":"완료를 확인했습니다."}
```

`decision`은 `AGREE` 또는 `DISAGREE`다. 사유는 최대 1000자이며 `DISAGREE`에서는 공백 제외 필수다. 수행자가 본인의 완료 요청을 승인하거나 제3의 관리자가 일반 확인 API로 승인할 수 없다. 확인 성공의 같은 재시도는 다시 지급하지 않는다.

## 취소

`POST /api/errands/{id}/cancellation-requests`

```json
{"requestId":"ffb74ab5-9ba5-4b25-9ac4-b27112673525","reason":"요청을 취소하고 싶습니다."}
```

사유는 공백 제외 필수·최대 1000자다.

- **선정 전:** 요청자만 즉시 취소할 수 있다. 글과 보관 상태를 `CANCELLED`·`RELEASED`로 바꾸고 대기 신청을 거절한다. 기한은 없으며 새 환급 포인트를 발행하지 않는다.
- **선정 후:** 당사자 중 한 명이 요청하면 `CANCELLATION_PENDING`이다. 요청을 시작하지 않은 상대방만 같은 `/actions/{actionId}/respond` API로 응답한다.
- 상대방의 `AGREE`는 보관 해제와 취소를 함께 확정한다. `DISAGREE`는 보관을 유지하며 운영자 검토로 이관한다.
- 같은 대기 취소 요청의 반복은 최초 48시간 기한을 유지한다. 양쪽이 각자 요청을 만드는 대신 상대방 요청에 명시적으로 응답해야 한다.

## 48시간과 운영자 검토

선정 후 완료·취소 요청이 최초 기한에 도달하면 `UNDER_REVIEW`로 이관한다. **자동으로 돈을 지급하거나 돌려주지 않는다.**

- 기본 스캐너는 60초 간격으로 현재 미처리 요청 중 기한이 지난 건을 최대 100건 처리한다. 여러 서버가 검사해도 같은 글 행 잠금과 상태 검사로 한 번만 이관한다.
- 당사자 동작과 `GET /workflow`도 현재 시각을 검사한다. 스캐너가 아직 실행되지 않아도 기한 후 당사자 승인은 불가능하다.
- 기한 후 승인 시도는 `409 ERRAND_REVIEW_REQUIRED`지만, 검토 이관 자체는 DB에 남는다. 최초 요청·기한을 다시 시작하지 않는다.
- `POST /api/errands/{id}/actions/{actionId}/review`에 필수 사유를 보내 당사자가 기한 전에도 검토를 요청할 수 있다. 반복 요청은 최초 검토 시각·사유를 유지한다.
- 이관된 기존 요청 자체가 검토 사건이다. 새 사건을 중복 생성하지 않는다.

검토로 이관한 뒤 당사자의 직접 완료 확인·취소 합의·새 완료/취소 요청은 거절한다. 이미 처리된 기존 UUID의 재시도는 상태 조회 결과만 반환할 수 있으며 돈이나 기한을 변경하지 않는다.

## 의견 제출·열람

| 메서드·경로 | 규칙 |
| --- | --- |
| POST `/api/errands/{id}/actions/{actionId}/opinions` | 검토 중 당사자만 제출 |
| GET 같은 경로 | 요청자·선정된 수행자·관리자만 조회 |

```json
{"requestId":"909da675-37ee-4d2f-bef1-c383b608e658","content":"처리 상황을 설명합니다."}
```

의견은 공백 제외 필수·최대 2000자다. 동일 키·동일 내용은 기존 의견을 반환하고, 같은 키의 다른 내용은 `409 ERRAND_REQUEST_CONFLICT`다. 제출 시각·ID 오름차순으로 페이지 조회하며, 제3의 회원은 열람할 수 없다. 의견은 요청 시각·기한·검토 시작 시각을 변경하지 않고 정산도 실행하지 않는다. 사건 종결 뒤 새 의견은 받지 않지만, 이미 저장된 의견의 같은 키 재전송은 기존 결과를 반환한다. 관리자 제3자는 의견 작성 대신 판정 사유를 기록한다.

## 운영자 최종 판정

| 메서드·경로 | 결과 |
| --- | --- |
| GET `/auth/admin/errand-reviews` | 미처리 검토 목록. 검토 시작 시각·ID 오름차순 |
| POST `/auth/admin/errand-reviews/{actionId}/resolve` | 최종 판정·정산 |

```json
{"decision":"COMPLETE","reason":"당사자 의견을 검토해 수행 완료로 판정합니다."}
```

`decision`은 `COMPLETE` 또는 `CANCEL`, `reason`은 공백 제외 필수·최대 2000자다. 완료 요청·취소 요청 중 어느 종류의 검토에서도 운영자가 자료에 근거해 둘 중 하나를 정한다.

- `COMPLETE`: 보관 전액 이전, 글 `COMPLETED`, 보관 `SETTLED`.
- `CANCEL`: 보관 해제, 글 `CANCELLED`, 보관 `RELEASED`.
- ADMIN만 처리하며, ADMIN이라도 본인이 요청자·수행자인 사건은 판정할 수 없다. 다른 운영자가 처리해야 한다.
- 판정자 ID·사유·최초 판정 시각을 저장한다. 같은 판정 재시도는 최초 기록을 유지하며 반대 판정은 `409`다.
- 당사자는 운영자 판정을 바꾸거나 별도 확인·취소 호출로 돈을 재처리할 수 없다.

이번 구현은 수동 판정 API를 제공한다. 담당자 자동 배정, 운영자 처리 기한, 구체적인 판정 기준과 이의 제기 절차를 자동으로 정한 것은 아니다. 의견 길이와 열람 범위는 위 계약의 기본값을 사용한다.

## 진행 응답과 권한

`GET /api/errands/{id}/workflow`는 당사자·관리자만 볼 수 있다. 주요 필드는 다음과 같다.

| 필드 | 의미 |
| --- | --- |
| status | 기존 글의 기본 상태 |
| workflowStatus | `MATCHING`, `IN_PROGRESS`, `COMPLETION_PENDING`, `CANCELLATION_PENDING`, `UNDER_REVIEW`, `COMPLETED`, `CANCELLED` |
| requesterId / performerId | 요청자·선정 수행자 ID |
| rewardPoints / fundingStatus | 보상 P와 실제 보관 상태. 과거 미확보 글은 fundingStatus가 null |
| currentAction | 숫자 ID, 최초 UUID, 종류·상태, 요청 시각·기한, 응답·검토·판정 기록. 요청이 없으면 null |
| permissions | 현재 호출자의 요청·응답·의견·판정 가능 여부 |

`permissions`는 `canRequestCompletion`, `canRequestCancellation`, `canRespond`, `canSubmitOpinion`, `canResolveReview`다. 화면 표시용이며 서버가 같은 역할·현재 단계를 다시 검사한다. 내 정보의 `permissions.canReviewErrands`는 ADMIN 역할 표시이고, 본인 사건 판정 금지 같은 건별 조건은 진행 응답의 권한을 따른다.

## 정산 일관성과 과거 글

모든 변경은 `READ_COMMITTED` 트랜잭션에서 글 행을 잠근다. 선정·판정·승인·검토 스캐너가 경합해도 현재 상태를 다시 확인한다. 포인트 변경은 앞선 보관 서비스의 정렬된 회원 잠금과 원장 고유 참조키를 사용한다. 완료/취소 확정과 두 원장·보관·요청 상태는 함께 커밋하거나 함께 롤백한다.

보관 기록 없는 과거 글은 임의로 확보·환급하지 않는다. 모집 중 글은 작성자가 기존 수정 API로 실제 보상을 확보한 뒤 선정할 수 있다. 미확보 상태에서 선정·완료 정산은 거절된다. 과거 미확보 수행 건은 통계 API의 미확인 상태를 유지한다. 실제 탈퇴·보관 기간 정책, 후기·푸시·신고 등 다른 항목은 이 작업에 포함하지 않는다.

## 오류·배포·검증

오류는 공통 `ErrorResponse`다. `400 VALIDATION_FAILED`, `401 UNAUTHORIZED`, `403 ERRAND_ACCESS_DENIED` 또는 관리자 권한 오류, `404 ERRAND_NOT_FOUND/ERRAND_APPLICATION_NOT_FOUND/ERRAND_ACTION_NOT_FOUND/POINT_HOLD_NOT_FOUND`, `409 ERRAND_STATE_CONFLICT/ERRAND_REVIEW_REQUIRED/ERRAND_REQUEST_CONFLICT`와 기존 포인트 오류를 제공한다. 경로의 글·신청·요청 조합이 맞지 않으면 `404`다.

앞선 프로필·포인트 변경 뒤 **배포 전 `docs/sql/errand-flow.sql`을 적용**한다. 진행 상태·현재 요청 ID와 신청·완료/취소 요청·재시도 키·의견 테이블을 만든다. 기존 기본 상태는 보존하고 과거 요청·선정·돈을 만들지 않는다. 재실행해도 진행 중인 새 대기·검토 단계를 초기화하지 않는다. 기존과 같이 `JPA_DDL_AUTO=validate`로 시작한다. 운영 DB 적용과 배포는 별도로 진행한다.

스캐너 설정은 기본값으로 동작하며 필요하면 `app.errands.review-scan-enabled`, `app.errands.review-scan-delay-ms`, `app.errands.review-scan-initial-delay-ms`를 조정할 수 있다. 당사자 동작의 기한 검사는 스캐너 활성 여부와 무관하게 유지한다.

통합 테스트는 실제 컨트롤러·서비스·JPA와 조절 가능한 UTC 시계로 역할, 반복·동시 신청/선정/판정, 완료·양쪽 취소, 47시간 재시도, 정확히 48시간 이관, 검토 후 당사자 정산 차단, 의견·관리자 권한, 원장 실패 롤백, 과거 미확보 글, SQL 재실행과 Swagger를 검사한다. H2 MariaDB 모드 결과이며 실제 MariaDB와 앱 실기기 검증은 별도다. 생성 명세는 `build/api-docs/haazy-errand-flow.json`에 기록한다.

```sh
./gradlew test --tests 'com.haazy.org.backend.errand.ErrandWorkflow*'
```
