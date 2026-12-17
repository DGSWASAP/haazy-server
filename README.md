# haazy-server

보안 점검 22개 항목의 반영 상태와 API 변경 사항은 [보안 수정 안내](docs/security-remediation.md)를 참고합니다.
분산 요청 제한과 채팅 세션·의존성 보완의 배포 절차는 [후속 보안 수정 안내](docs/security-followup.md)를 참고합니다.
회원 탈퇴 API와 DB 적용 순서는 [회원 탈퇴 안내](docs/withdrawal.md)를 참고합니다.
공지 게시판 API와 DB 적용 순서는 [공지 게시판 안내](docs/notices.md)를 참고합니다.

## DB 마이그레이션

- 신규 DB는 [빈 MariaDB 설치 절차](docs/fresh-install.md)에 따라 현재 엔티티로 생성하고
  카테고리를 별도로 초기화한 뒤 `validate`로 다시 기동합니다. 아래 기존 DB용 이관 SQL은 일괄 실행하지 않습니다.
- 기존 DB: 아직 적용하지 않은 경우에만 `docs/sql/google-email-signup.sql`을 먼저 적용하고,
  `docs/sql/user-id-to-email.sql`, `docs/sql/email-verification.sql`
  순서로 적용합니다. 단발성 SQL은 이미 반영된 경우 건너뜁니다.

기존 `google-email-signup.sql`은 배포 이력을 보존하기 위해 수정하거나 재실행하지 않습니다.
`user-id-to-email.sql`은 `user_id`만 있는 상태, `email`만 있는 상태, 두 컬럼이 함께 있는
상태를 처리하며 재실행할 수 있습니다. 두 컬럼의 값이 충돌하거나 이메일 중복이 있으면
데이터 손실을 막기 위해 중단됩니다. 자세한 내용은 `src/main/java/com/haazy/org/backend/user/README.md`를 참고합니다.

기존 DB에는 `docs/sql/community-like-unique.sql`을 적용해 커뮤니티 좋아요에 `(post_id, user_id)` 유니크 인덱스를 추가합니다.
사진 첨부를 지원하는 서버를 기동하기 전에 기존 DB에 `docs/sql/community-post-photos.sql`을 적용합니다.
API 계약과 앱 연동 방법은 [커뮤니티 사진 문서](docs/community-post-photos.md)를 참고하세요.
이미 중복 저장된 좋아요는 가장 먼저 저장된 1건만 남기고 삭제하므로, 스크립트 안의 조회문으로 삭제될 행 수를 먼저 확인합니다.
재실행할 수 있습니다.

기존 Hibernate 생성 DB에서 내 포인트 거래 내역이 느리면 `SHOW INDEX FROM point_transactions`로
`(user_id, created_at, id)` 인덱스를 확인합니다. 누락된 경우 MariaDB 11.4에서
[포인트 내역 인덱스 SQL](docs/sql/point-history-index.sql)을 적용할 수 있습니다.
`point-transactions.sql`로 만든 DB와 현재 엔티티로 만든 신규 DB는 이미 이 인덱스를 포함합니다.
SQL은 다른 이름으로 같은 정렬을 지원하는 인덱스도 재사용합니다.
같은 이름의 다른 정의 또는 `(user_id, created_at)`만 선언한 인덱스는 `SHOW CREATE TABLE`과
`EXPLAIN`으로 확인합니다. InnoDB에서는 보조 인덱스에 기본 키가 따라붙을 수 있습니다.
생성은 원장 크기에 따라 시간과 디스크를 사용하므로 다른 DDL과 겹치지 않는 저부하 시간에 실행합니다.
`LOCK=NONE`이나 `ALGORITHM=INPLACE` 미지원, 메타데이터 잠금 대기(5초) 실패 시 DB 상태를 확인한 뒤 재시도합니다.

## 가입 약관과 서버 내장 가입 화면

`/account/index.html`은 이메일 인증을 마치면 `GET /api/info/public`에서 약관 링크와 버전을 읽습니다.
현재 약관이 있으면 사용자가 직접 동의한 버전만 `POST /auth/user/signup`의 `termsVersion`으로 보냅니다.
안내 조회 실패 시에는 가입 요청을 보내지 않고 같은 인증으로 다시 조회할 수 있습니다.
가입 정보 검증에 실패한 뒤에도 약관 버전이 제공되지 않으면 입력을 유지한 채 약관을 다시 불러올 수 있습니다.
약관 변경으로 가입이 거절되면 최신 약관에 다시 동의해야 합니다.

- 기본 가입 정책은 현재 버전을 요구합니다. `APP_INFO_TERMS_URL`에 유효한 HTTPS 안내 주소를,
  `APP_INFO_TERMS_VERSION`에 실제 공개된 약관의 버전을 설정합니다. 영문·숫자 및 `.`, `_`, `-`를 합쳐 1~64자입니다.
  모든 인스턴스에서 같은 안내와 버전을 제공하고 가입 전에 공개 응답에서 두 값을 확인하세요.
- 안내에서 버전을 제공하지 않는 경우 기존 요청 형식을 유지합니다. 버전 없는 가입은 서버의
  `APP_SIGNUP_ALLOW_LEGACY_WITHOUT_TERMS` 호환 설정이 켜진 경우에만 허용되며 동의 기록은 남기지 않습니다.
  기본값은 `false`입니다. 설정을 임의로 켜거나 임의의 버전을 기록하지 않습니다.
- 약관 저장 기능 도입 전 DB만 [기존 약관 이관 SQL](docs/sql/signup-terms.sql)의 사전 점검을 따릅니다.
  새 스키마와 이미 두 열이 있는 DB에는 다시 실행하지 않습니다. 이 화면 변경에 추가 DDL은 필요 없습니다.

## 인증 보안 설정

- 서버 시작 전에 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`을 환경변수로 설정합니다.
  JWT 키는 환경별로 새로 생성한 Base64 값(디코딩 후 최소 32바이트)을 사용합니다.
  이전 기본값이나 노출된 비밀값을 사용 중이면 배포 전에 교체합니다. JWT 키를 교체하면 기존 액세스 토큰이 무효화됩니다.
- 인증 변경이 적용되지 않은 기존 DB에는 새 앱을 시작하기 전에 `docs/sql/auth-security-version.sql`, `docs/sql/auth-session-replay.sql`,
  `docs/sql/chat-history-access.sql`, `docs/sql/auth-session-cleanup.sql`을 순서대로 적용합니다. 마지막 스크립트는 앱을 중지한 상태에서 실행합니다.
  이번 버전 시작 전에는 `docs/sql/shared-security-rate-limits.sql`도 적용해야 합니다.
  비밀번호나 사용자 등급이 바뀌면 이전 액세스·리프레시 토큰이 무효화되고 활성 채팅 연결이 종료됩니다.
  사용자 삭제 시에도 활성 채팅 연결을 종료합니다. 계정당 세션은 최대 5개이며, 초과 로그인 시 가장 먼저 발급된 세션이 종료됩니다.
  만료·무효화된 세션과 만료된 리프레시 토큰 재사용 기록은 주기적으로 정리합니다.
- 로그인 요청은 10분에 IP별 60회·같은 IP와 이메일 조합별 10회, 가입 인증메일은 IP별 30회로 제한합니다.
  인증번호 확인과 Google 로그인은 각각 IP별 60회, 토큰 갱신은 IP별 120회로 제한합니다. 비밀번호 변경과 Google 연동은
  각각 계정별 5회, 두 API를 합해 IP별 60회로 제한합니다. 모두 10분 기준입니다.
  이미 가입한 이메일로 인증메일을 요청하면 `409 DUPLICATE_EMAIL`을 반환합니다.
  Google 로그인·연동에는 `@dgsw.hs.kr` 이메일과 학교 Google Workspace 도메인이 필요합니다.
  인증·채팅 요청 제한은 공유 DB를 통해 서버 간 합산 적용합니다. 프록시 뒤에서는 실제 접속 주소를 `X-Real-IP`로 덮어쓰는
  프록시의 직접 연결 IP를 `AUTH_TRUSTED_PROXY`에 설정합니다. 여러 IP는 쉼표로 구분하며, 설정된 프록시의 단일 IP 헤더만 신뢰합니다.
  설정을 비워두면 서버와 직접 연결한 상대의 IP를 사용합니다.
- Mailcow 내부 SMTP처럼 인증 없이 접속하도록 제한된 SMTP 경로에서는
  `MAIL_SMTP_AUTH=false`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_FROM`을 설정하고 `MAIL_USERNAME`과
  `MAIL_PASSWORD`를 비워도 됩니다. 기존 `SPRING_APPLICATION_JSON`에 SMTP 인증 옵션을 지정했다면
  중복 설정을 제거합니다. SMTP는 STARTTLS와 서버 이름 검증을 요구하므로
  사설 인증서를 쓰는 경우 JVM 신뢰 저장소를 유지해야 합니다.

- 세션 ID가 없는 이전 액세스 토큰은 배포 후 갱신 또는 재로그인이 필요합니다.
  브라우저 채팅은 `CORS_ALLOWED_ORIGINS`에 지정한 출처에서 연결합니다.

## Swagger

로컬과 운영 모두 현재 등급이 `ADMIN`인 계정만 문서를 볼 수 있습니다.

1. 서버의 `/account/index.html#swagger`에서 기존 관리자 계정으로 로그인합니다.
2. **관리자 Swagger 열기**를 누른 뒤 **Swagger 문서 보기 (새 탭)** 링크를 엽니다.
3. 사용 후 문서 탭을 닫고 원래 계정 화면에서 **로그아웃**합니다. 탭을 닫거나 새로고침하는 것만으로는 로그아웃되지 않습니다.

브라우저는 HTTPS를 사용하세요. 로컬 개발은 Chromium의 `http://localhost:8080/account/index.html#swagger`처럼
서버 포트로 접속할 수 있습니다. 문서용 쿠키는 최대 10분간 유지되며 기존 액세스 토큰 만료나 세션 취소 시 더 일찍 접근이 종료됩니다.
쿠키만 만료되면 계정 화면에서 **관리자 Swagger 열기**를 다시 누릅니다.

직접 명세를 조회하려면 `GET /v3/api-docs/haazy`에 관리자 액세스 토큰을 `Authorization: Bearer …` 헤더로 보냅니다.
문서 열람용 쿠키로 일반 API나 관리자 API를 호출할 수 없습니다. Swagger에서 API를 실행할 때는 **Authorize**에
해당 API 권한이 있는 액세스 토큰을 별도로 입력합니다. 추가 DB 변경이나 환경 변수는 없습니다.

## 채팅 배포와 연동

- 답장 원문 연결에는 [채팅 답장 이관 절차](docs/chat-sync.md#답장-원문-연결)를 따릅니다. 기존 사진 묶음 이관까지 완료한 환경에서
  [chat-replies.sql](docs/sql/chat-replies.sql)을 먼저 적용하고 서버 전체, 웹 순서로 배포합니다.
- 글 삭제·사진 묶음을 지원하는 버전은 [채팅 이관 순서](docs/chat-sync.md#글-삭제와-사진-묶음)를 따릅니다. 기존 DB 백업과 복구 연습 후
  [chat-albums.sql](docs/sql/chat-albums.sql)을 먼저 적용합니다. 모든 서버를 업데이트한 뒤 웹을 배포합니다.

- 아직 채팅 길이 변경을 반영하지 않은 기존 DB에는 앱 배포 전에 `docs/sql/chat-hardening.sql`을 적용합니다. 참여자·발신자 이메일은 254자,
  메시지 본문은 1000자까지 저장하도록 컬럼 길이를 조정합니다.
- 채팅 초대와 알림함이 포함된 서버를 시작하기 전에 기존 DB에
  [채팅 초대·알림함 마이그레이션](docs/sql/chat-invitations-inbox.sql)을 적용합니다.
  이전 버전의 이 SQL을 이미 실행한 DB에도 수정본을 다시 적용합니다. 나머지 초대·알림함 변경이
  반영된 상태라면 파일 첫 부분의 `SET @invitation_kind_ddl`과 `EXECUTE IMMEDIATE` 두 문장만
  같은 연결에서 순서대로 실행할 수 있습니다. 같은 컬럼의 다른 스키마 변경과 겹치지 않게 하고, 먼저
  `SHOW CREATE TABLE push_notifications`로 `kind` 정의를 확인합니다. 구형 Hibernate ENUM이면
  기존 값 뒤에 `CHAT_INVITATION`을 추가하며, 문서의 `VARCHAR(40)`과 이미 해당 값이 있는 ENUM은 그대로 둡니다.
  현재 엔티티로 생성한 새 DB는 이 보정이 필요 없습니다.
  보정은 InnoDB의 즉시 DDL과 동시 쓰기를 요구합니다. 메타데이터 잠금을 5초 안에 얻지 못하면
  다른 DDL이나 장기 트랜잭션 종료 후 재실행합니다. 사용자 정의 기본값·주석 등으로 정의 검토 오류가 나거나
  즉시 DDL이 지원되지 않으면 `SHOW CREATE TABLE` 결과로 별도 이관 계획을 확인합니다.
  신규 앱은 회원 검색 결과의 ID로 방을 만들고, 그룹방 초대는 수신자가 수락해야 회원이 추가됩니다.
  기존 이메일 API는 이전 앱과 호환됩니다.
- 초대는 그룹방에서만 됩니다. 1:1 방에서 초대하면 `403 CHAT_DIRECT_INVITE_NOT_ALLOWED`를 반환하므로,
  여러 명이 대화하려면 기존 상대와 초대할 사람을 모두 넣어(본인 포함 3명 이상) 새 그룹방을 만듭니다(2명이면 1:1 방이 됩니다). 생성자 정보가 없는 기존 그룹방은
  현재 참여자가 초대할 수 있으며, 처음 초대한 참여자가 생성자로 기록됩니다.
- `GET /api/chat/rooms/{id}/messages`는 최신 500건을 시간 오름차순으로 반환합니다.
  `limit`은 최대 1000이며, 이전 대화는 응답의 첫 메시지 ID를 `beforeId`로 전달해 조회합니다.
- 오류는 발신자의 `/user/queue/chat.error`에서만 받습니다. `/topic/chat.error`의 전송과 구독은 차단합니다.
  프론트의 기존 공용 오류 구독은 배포 전에 개인 오류 큐로 전환해야 합니다.
- 공유 DB 세션 검사는 기본 500ms 주기입니다. 마지막 확인이 1초 이상 지났거나 검사가 실패하면
  송수신을 차단합니다. DB가 느리거나 장애가 나면 채팅 연결이 종료될 수 있으므로 정상화 후 재연결합니다.
- 송신 버퍼, 미인증 연결 수와 전송 속도는 `.env.example`의 `CHAT_WS_*`, `CHAT_SEND_*`로
  조정할 수 있습니다. 기본값은 `src/main/resources/application.yml`에 정의되어 있습니다.

### 임시 인증 기록 자동 정리

서버 시작 1분 뒤 첫 작업을 실행하고, 매 실행이 끝난 뒤 1시간 간격으로 테이블별 최대 100건을 정리합니다.
사용 가능 기간과 삭제 시점은 다릅니다. **삭제 전 24시간의 여유**를 두며 유효 기간을 연장하지 않습니다.

- `email_verifications`는 인증 코드와 재전송 제한이 모두 끝나고, 가입 토큰이 없거나 그 토큰도 만료된 상태로
  24시간이 지난 행만 정리합니다. 가입 토큰 해시와 유효 기한 중 한쪽만 기록된 행은 건너뜁니다.
- `password_reset_codes`는 코드 만료 후 24시간이 지난 행만 정리합니다.
- 후보를 찾은 뒤 삭제할 때 같은 조건을 다시 확인합니다. 재발급은 해당 인증 행을 잠급니다.
  계정, 가입 지급 이력, 회원 프로필, 거래 내역 및 요청 제한 기록은 이 작업의 대상이 아닙니다.
  기존 두 테이블을 사용하므로 새 테이블이나 별도 운영 작업은 필요하지 않습니다.

### 학교 이메일로 비밀번호 재설정

로그인 없이 JSON으로 호출합니다. 이메일은 앞뒤 공백을 제거하고 소문자로 정규화하며 `@dgsw.hs.kr` 주소만 받습니다.

| POST 경로 | JSON 필드 | 결과 |
| --- | --- | --- |
| `/auth/user/password-reset/otp/send` | `email` | 기존 발송과 동일하게 본문 없는 202입니다. 활성 회원에게 숫자 6자리를 보냅니다. |
| `/auth/user/password-reset/otp/verify` | `email`, `code` | 앞의 0을 포함하는 6자리 문자열을 확인하고 즉시 소모합니다. 200 응답의 `resetToken`은 43자 Base64url 문자열이며 `expiresIn`은 300초입니다. |
| `/auth/user/password-reset/otp/complete` | `email`, `resetToken`, `newPassword` | 토큰을 한 번 사용해 비밀번호를 변경하고 기존 세션을 종료합니다. 성공하면 본문 없는 204입니다. |
| `/auth/user/password-reset/send` | `email` | 유효한 요청은 본문 없는 202입니다. 활성 회원에게만 기존 발신 주소로 메일을 보냅니다. 미가입·탈퇴 주소와 60초 이내 재요청도 같은 응답입니다. |
| `/auth/user/password-reset/confirm` | `email`, `code`, `newPassword` | 성공하면 본문 없는 204입니다. 모든 기기의 기존 인증이 만료되므로 새 비밀번호로 로그인하세요. |

- 기존 클라이언트는 `send`와 `confirm`에서 소문자 16진수 32자리 코드를 계속 사용합니다. 웹은 서버의 모든 인스턴스가 세 OTP 경로를 지원한 뒤에 배포하세요.
- 두 종류의 메일 코드는 10분간 유효하며 계정당 하나의 복구 요청만 유지합니다. 어느 경로든 재발급하면 앞선 코드나 변경 토큰은 무효가 됩니다. 단계마다 실패 5회, 성공 또는 계정 인증 버전 변경 시 사용할 수 없습니다. 가입 인증과 별개입니다.
- 기존 `password_reset_codes.code_hash`에 32자리 코드의 기존 해시 또는 단계별 접두사가 붙은 HMAC-SHA256 값을 저장합니다. OTP와 변경 토큰에는 기존 JWT 비밀에서 별도로 파생한 키와 계정 ID를 사용합니다. 키를 교체하면 진행 중인 OTP 요청은 다시 시작해야 합니다. 기존 복구 테이블이 있으면 새 SQL이나 환경 변수는 필요 없습니다.
- 새 비밀번호에는 기존 변경 정책(영문·숫자·특수문자 포함, 8~72자, UTF-8 최대 72바이트)을 적용합니다. 요청 검증 실패는 400, 형식이 맞지만 쓸 수 없는 코드와 토큰은 400 `INVALID_PASSWORD_RESET_CODE`입니다.
- 10분간 발송은 IP당 30회·주소당 5회, 확인과 변경은 두 방식 합산 IP당 60회·주소당 15회까지입니다. 한도 초과는 429입니다. DB 공유 제한을 사용하며, 발송 큐가 가득 차거나 발신 주소가 없으면 503입니다. 202는 접수 결과입니다. SMTP 실패나 재시작으로 메일이 도착하지 않으면 60초 후 다시 요청할 수 있습니다.
- **배포 전** 기존 `users` 및 [공유 요청 제한 테이블](docs/sql/shared-security-rate-limits.sql)을 확인하고 [복구 코드 테이블 SQL](docs/sql/password-reset-codes.sql)을 먼저 적용하세요. 이미 테이블이 있으면 `SHOW CREATE TABLE password_reset_codes`로 열과 외래 키를 대조하세요. `IF NOT EXISTS`는 기존 정의를 수정하지 않습니다. 이후 서버를 `validate`로 기동하세요. 구버전으로 되돌릴 때 새 테이블은 유지할 수 있습니다.
- 기존 회원가입 메일과 같은 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` 및 TLS 설정을 사용합니다. 별도 복구 키나 이메일 원문 로그는 필요하지 않습니다.
