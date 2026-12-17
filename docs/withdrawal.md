# 회원 탈퇴

## 탈퇴 사전 조회

`GET /api/users/me/withdrawal`은 Bearer JWT의 계정을 기준으로 `200 OK`와 `Cache-Control: no-store`를 반환합니다. `pointBalance`는 포인트 원장의 전체 잔액입니다. 차단 사유가 있으면 `confirmationToken`은 `null`입니다.

```json
{
  "pointBalance": 100,
  "blockers": [],
  "confirmationToken": "<서버가 발급한 확인 토큰>"
}
```

| 값 | 화면 안내 |
| --- | --- |
| `ERRAND_MATCHING` | 작성한 모집 중 심부름을 먼저 취소해 주세요. |
| `ERRAND_UNFINISHED` | 진행 중인 심부름을 마무리해 주세요. 완료·취소 대기와 운영자 검토가 포함됩니다. |
| `POINT_HOLD_OR_SETTLEMENT_PENDING` | 보관 또는 정산 중인 포인트가 남아 있어요. |
| `ERRAND_APPLICATION_PENDING` | 모집 중인 심부름에 낸 신청을 먼저 철회해 주세요. |
| `POINT_BALANCE_REVIEW_REQUIRED` | 원장 잔액이 음수입니다. 운영자가 잔액을 확인해야 합니다. |

신청 철회와 모집 취소에는 기존 심부름 API를 사용합니다. 처리한 뒤 사전 조회를 다시 호출합니다.

## 탈퇴 확정

`POST /api/users/me/withdrawal`에 사전 조회와 같은 로그인 세션의 Bearer JWT를 보냅니다. 앱에 조회 잔액을 표시한 뒤 탈퇴와 포인트 소멸에 명시적으로 동의한 경우에만 요청합니다. 확인 토큰은 해당 계정, 로그인 세션, 보안 버전, 조회 잔액에 묶이며 5분 동안 유효합니다.

```json
{
  "consent": true,
  "confirmationToken": "<사전 조회에서 받은 확인 토큰>"
}
```

| 응답 | 앱 처리 |
| --- | --- |
| `204 No Content` | 탈퇴가 완료됐습니다. 저장한 액세스·리프레시 토큰과 개인 캐시를 지우고 로그인 화면으로 이동합니다. |
| `400 WITHDRAWAL_CONSENT_REQUIRED` | 동의에 JSON 불리언 `true`가 필요합니다. |
| `400 VALIDATION_FAILED` | 요청 본문과 확인 토큰을 확인합니다. |
| `401 UNAUTHORIZED` | 인증이 만료됐거나 계정 세션이 종료됐습니다. 성공 후 같은 요청을 재전송하면 기존 토큰은 `401`을 받습니다. |
| `409 WITHDRAWAL_BLOCKED` | 차단 사유가 남아 있습니다. 사전 조회를 다시 호출해 현재 사유를 표시합니다. |
| `409 WITHDRAWAL_CONFIRMATION_CHANGED` | 잔액이 변경됐거나 확인 토큰이 유효하지 않습니다. 사전 조회 후 다시 동의를 받습니다. |

## 계정과 기록 처리

- 서버는 계정을 잠근 뒤 차단 사유와 잔액을 재확인합니다. 같은 잠금을 쓰는 심부름 신청·선정·포인트 처리와 경합해도, 탈퇴한 회원에게 새 매칭이나 정산을 만들 수 없습니다.
- 포인트 소멸과 개인정보 정리는 한 트랜잭션에서 처리합니다. 양수 잔액은 한 건으로 전액 차감합니다. 0P도 회원별 소멸 기록을 남깁니다.
- 이메일, 비밀번호 해시, Google 계정 연결, 실명, 닉네임, 프로필 소개와 아바타 선택을 정리합니다. 로그인 세션과 연결된 푸시 기기 및 토큰도 폐기하고 커밋 뒤 채팅 소켓을 종료합니다. 다른 회원이 탈퇴 계정의 공개 프로필을 조회하면 `404 USER_NOT_FOUND`를 받습니다.
- 회원 ID와 공동 콘텐츠는 보존합니다. 게시글과 댓글의 `authorNickname`, 채팅의 `senderNickname`과 `members[].nickname`은 `탈퇴한 사용자`를 반환합니다. 채팅의 구형 이메일 필드는 익명 식별자로 바뀝니다. 채팅 참여자 ID, 이력 범위, 사진과 자유 입력 본문은 보존합니다.
- 포인트 거래·탈퇴·신고·가입 중복 확인 기록과 기존 문의 이력을 보존합니다. 보관 기간은 운영 정책에서 정합니다. 같은 이메일로 다시 가입하면 새 회원 ID를 받으며 기존 채팅 참여권과 이미 지급된 가입 포인트를 다시 받지 않습니다.

## DB 적용

`JPA_DDL_AUTO=validate` 환경에서는 [포인트 소멸 기록 SQL](sql/withdrawal-point-receipts.sql), [계정 탈퇴 SQL](sql/account-withdrawal.sql) 순으로 적용하고 새 앱을 시작합니다.

탈퇴 시 생성하는 익명 주소는 이전 채팅 스키마에서도 저장할 수 있도록 50자 이내로 제한합니다.
기존 익명 주소는 변경하지 않습니다. 일반 회원의 이메일은 최대 254자이므로
[채팅 이관](sql/chat-sync.sql) 후에는 `chat_messages.sender`와
`chat_room_participants.username`이 모두 `VARCHAR(254)`인지 확인합니다.
Hibernate의 `validate`가 성공해도 이전 길이 제한이 남아 있을 수 있습니다.
