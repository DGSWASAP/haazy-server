# 설정·안내 API 연결

## 적용 범위

설정 안내 링크 조회, DB 문의 접수·조회·관리자 처리, 회원별 알림 수신 설정을 제공합니다.
기준 develop은 6f3ad65입니다. 기존 인증 필터, JwtPrincipal, UserRepository의 계정 잠금과
공통 오류 응답을 재사용합니다.

## 안내 링크

| 메서드·경로 | 인증 | 반환 |
| --- | --- | --- |
| GET /api/info/public | 공개 | terms, privacy, termsVersion |
| GET /api/info/member | 회원 JWT | notices |

약관·개인정보처리방침 주소는 `application.yml`에 기본값이 있습니다. `APP_INFO_TERMS_URL`과
`APP_INFO_PRIVACY_URL`로 변경할 수 있습니다. 외부 공지 주소(`APP_INFO_NOTICES_URL`)의 기본값은 비어 있습니다.

`termsVersion`은 약관 링크가 `CONFIGURED`이고 `APP_INFO_TERMS_VERSION`이 영문·숫자·점·밑줄·붙임표로 구성된
1~64자일 때만 해당 문자열입니다. 나머지 경우에는 `null`입니다. 링크 상태만으로 가입 가능 여부를
판단할 수 없습니다. [가입 약관 설정과 동의 절차](../README.md#가입-약관과-서버-내장-가입-화면)를 확인합니다.

각 링크는 다음 구조입니다.

```json
{"status":"UNCONFIGURED","url":null}
```

- CONFIGURED는 유효한 HTTPS URL입니다. 문서 내부 앵커를 포함할 수 있습니다.
- UNCONFIGURED는 빈 설정입니다. 앱은 링크 버튼을 비활성화하고 준비 중으로 표시합니다.
- INVALID_CONFIGURATION은 URL 형식 오류, HTTPS 이외의 방식, 호스트 없음, 사용자 인증정보가 포함된 URL입니다. 주소는 반환하지 않습니다.
- 미설정과 잘못된 설정도 조회 자체는 HTTP 200입니다. 임의 주소나 법률 문서를 생성하지 않습니다.
- 공지는 회원 전용으로 설정했습니다. 외부 공지 사이트 자체의 접근 권한은 해당 사이트가 관리합니다.

## 문의 접수

모든 문의 API는 Bearer JWT가 필요합니다. URL이나 본문에 대상 회원 ID를 받지 않고 JWT로 작성자를 결정합니다.

`POST /api/users/me/inquiries`

```json
{
  "requestId":"7e581649-c3e8-4c69-824b-530f81cb19ca",
  "title":"채팅 알림이 오지 않아요",
  "content":"앱의 채팅 수신 설정을 켰는데 알림을 받지 못했습니다."
}
```

- requestId는 클라이언트가 최초 전송 전에 생성한 UUID입니다. 네트워크 재시도에는 같은 UUID를 사용합니다.
- 제목은 1~100자, 내용은 1~5000자입니다. 원문의 길이를 먼저 검증하고 앞뒤 공백을 제거합니다. 공백만 있는 값은 허용하지 않습니다.
- DB 저장과 트랜잭션 커밋이 성공한 후 200과 고유 id를 반환합니다.
- 같은 회원의 requestId와 정규화한 제목·내용이 같으면 기존 id와 현재 처리 상태를 200으로 반환합니다.
- 같은 회원의 requestId로 다른 내용을 보내면 409 INQUIRY_REQUEST_CONFLICT입니다.
- requestId는 회원별로 구분됩니다. 다른 회원의 같은 UUID로 정보를 조회하거나 접수 ID를 재사용할 수 없습니다.
- 회원별 최근 10분 동안 신규 접수 5건까지 허용합니다. 6번째는 429 INQUIRY_RATE_LIMITED입니다.
- 한도는 저장된 접수 시각으로 계산해 서버 재시작과 여러 인스턴스 사이에서도 유지됩니다. 동일한 접수의 재시도는 신규 건수에 포함하지 않습니다.
- 신규 접수는 사용자 행을 잠그고 조회·저장하며 DB에도 (user_id, request_id) 고유 키를 둡니다.
- 저장·커밋 실패는 500이며 응답에 접수 id가 없습니다. 앱은 성공 화면을 띄우지 않고 원래 requestId로 재시도합니다.

응답 필드는 id, title, content, status, answer, createdAt, updatedAt입니다.
처리자 내부 계정 ID는 저장하지만 일반 응답에 노출하지 않습니다. 본문과 답변은 평문으로 렌더링합니다.

## 문의 목록·상세·처리

| 메서드·경로 | 권한 | 동작 |
| --- | --- | --- |
| GET /api/users/me/inquiries | 본인 | 본인 문의 목록 |
| GET /api/users/me/inquiries/{id} | 본인 | 본인 문의 상세·상태 |
| GET /api/admin/inquiries | ADMIN | 전체 문의 목록 |
| GET /api/admin/inquiries/{id} | ADMIN | 전체 문의 상세 |
| PATCH /api/admin/inquiries/{id} | ADMIN | 상태와 답변 교체 |

관리자는 보안 필터와 서비스에서 현재 DB 등급을 확인합니다.
일반 회원이 관리자 경로에 접근하면 403입니다. 내 문의 상세에서 타인의 ID는 없는 ID와 동일하게 404입니다.
일반 회원용 처리·삭제 API는 제공하지 않습니다.

목록은 page=0, size=20이 기본입니다. page는 0 이상, size는 1~100입니다.
createdAt DESC, id DESC 고정 정렬이며 sort 파라미터로 바꿀 수 없습니다.
같은 접수 시각에는 큰 id를 먼저 반환합니다. 빈 결과나 범위 밖 페이지도 200과 빈 content를 반환합니다.
각 HTTP 요청 시점의 목록이므로 페이지 조회 사이에 신규 접수가 있으면 페이지 위치가 바뀔 수 있습니다.

```json
{"content":[],"page":0,"size":20,"totalElements":0,"totalPages":0}
```

관리자 처리 요청은 다음 형식입니다.

```json
{"status":"ANSWERED","answer":"기기 알림 권한과 앱의 채팅 수신 설정을 함께 확인해 주세요."}
```

status는 OPEN, ANSWERED, CLOSED 중 하나이며 필수입니다. answer는 최대 5000자입니다.
ANSWERED에는 공백이 아닌 답변이 필수입니다. 답변의 앞뒤 공백은 제거합니다.
관리자 PATCH는 status와 answer를 함께 교체합니다. answer 생략·null은 기존 답변을 지웁니다.
처리자와 updatedAt을 저장합니다. 동시에 처리하면 마지막 커밋 결과를 표시합니다.

## 알림 수신 설정

| 메서드·경로 | 인증 | 동작 |
| --- | --- | --- |
| GET /api/users/me/notification-settings | 본인 JWT | 저장된 설정 조회, 최초에는 기본 행 저장 |
| PATCH /api/users/me/notification-settings | 본인 JWT | 부분 수정 |

```json
{"pushEnabled":true,"chatEnabled":true,"errandEnabled":true,"noticeEnabled":true}
```

기본값은 네 항목 모두 true입니다. 최초 조회·수정에서 DB에 저장합니다.
PATCH는 최소 한 개의 boolean 값이 필요합니다. 생략·null은 유지하고 false는 끕니다.
빈 객체 또는 모든 값이 null이면 400입니다. 전체 푸시를 꺼도 채팅·심부름 선택값은 보존합니다.
동시 부분 수정은 사용자 행 잠금으로 직렬화해 서로 다른 항목의 선택을 잃지 않게 합니다.
다른 회원의 설정을 수정하는 경로는 없고 대상은 JWT로 결정합니다.

`noticeEnabled`는 [알림함의 공지 표시](notices.md#알림함과-읽음-처리)를 결정합니다.
`pushEnabled`를 꺼도 이 값이 켜져 있으면 알림함에 공지가 보입니다.
기존 세 항목만 보내는 클라이언트는 사용자의 공지 설정을 그대로 유지합니다.
이 설정은 OS 권한·기기 토큰 등록·실제 발송 성공 여부를 나타내지 않습니다.
푸시 미리보기, 취침 모드, 마케팅 수신 정책은 포함하지 않습니다.

## 발송 담당자 계약

`PushOutbox`와 `PushEligibility`는 `NotificationPreferenceService.permission`으로
회원별 수신 여부와 설정 버전을 조회합니다. 발송 직전에는 재시도할 때도 회원·기기 설정과
등록 상태, 알림 대상의 현재 상태를 확인합니다.

- 회원 없음은 false입니다.
- 기존 회원의 설정 행이 없으면 기본값 true를 적용합니다. 이 메서드는 조회만 하고 설정을 생성하지 않습니다.
- CHAT은 pushEnabled AND chatEnabled입니다.
- ERRAND는 pushEnabled AND errandEnabled입니다.
- false이면 발송을 건너뜁니다. true이면 별도로 기기 토큰과 OS 권한에 따른 발송 가능 상태를 확인합니다.
- 조회와 실제 외부 발송은 원자적이지 않으므로 조회 직후 사용자가 끄면 이미 시작한 발송은 취소되지 않을 수 있습니다.
- 기기 등록과 FCM 발송은 [모바일 푸시](mobile-push.md)를 참고합니다.

## 오류와 보안

인증 없음·유효하지 않은 JWT는 401입니다.
타인의 문의는 404 INQUIRY_NOT_FOUND, 관리자 권한 없음은 403 FORBIDDEN입니다.
잘못된 JSON·UUID·타입·길이·상태·페이지는 400 VALIDATION_FAILED입니다.
문의 내용 충돌은 409, 신규 접수 한도 초과는 429입니다.
DB 장애는 500 INTERNAL_SERVER_ERROR입니다.
공통 오류 응답은 timestamp, status, code, message, path 형식을 사용합니다.
회원 안내·문의·알림 설정 응답은 Cache-Control: no-store입니다.

## DB 적용과 미정 정보

[기본 설정 SQL](sql/settings-info.sql)은 문의·알림 설정 테이블과 고유 키·목록 인덱스를 추가합니다.
기존 DB에서 공지 설정과 읽음 기록을 사용하려면 설정·공지·모바일 푸시 SQL 적용 후
[채팅 초대·알림함 SQL](sql/chat-invitations-inbox.sql)도 적용합니다.
알림함 SQL의 `notice_notification_reads`는 회원 또는 공지 행을 삭제하면 관련 읽음 기록도
삭제하도록 외래 키를 설정합니다. 기존 DB에 적용할 때는 같은 스키마의 격리 DB에서 먼저 검증합니다.

실제 약관·개인정보 처리방침·공지 URL이 필요합니다.
가입 전 공개가 필요한 추가 안내 또는 공개 공지가 있다면 공개 범위를 확정해야 합니다.
현재 결정한 기본값은 일반 서비스 알림 전체 true, 공지는 로그인 후 조회, 접수 한도는 10분 5건입니다.
문의 보관 기간과 회원 탈퇴 시 문의 처리 정책은 이 구현에서 정하지 않습니다.
