# haazy-server

## DB 마이그레이션

- 신규 DB: 현재 엔티티로 스키마를 생성한 뒤 `docs/sql/email-verification.sql`만 적용합니다.
  현재 스키마에는 `users.email`과 `google_subject`가 이미 포함됩니다.
- 기존 DB: 아직 적용하지 않은 경우에만 `docs/sql/google-email-signup.sql`을 먼저 적용하고,
  `docs/sql/user-id-to-email.sql`, `docs/sql/email-verification.sql`
  순서로 적용합니다. 단발성 SQL은 이미 반영된 경우 건너뜁니다.

기존 `google-email-signup.sql`은 배포 이력을 보존하기 위해 수정하거나 재실행하지 않습니다.
`user-id-to-email.sql`은 `user_id`만 있는 상태, `email`만 있는 상태, 두 컬럼이 함께 있는
상태를 처리하며 재실행할 수 있습니다. 두 컬럼의 값이 충돌하거나 이메일 중복이 있으면
데이터 손실을 막기 위해 중단됩니다. 자세한 내용은 `src/main/java/com/haazy/org/backend/user/README.md`를 참고합니다.

## 인증 보안 설정

- 서버 시작 전에 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`을 환경변수로 설정합니다.
  JWT 키는 환경별로 새로 생성한 Base64 값(디코딩 후 최소 32바이트)을 사용합니다.
  이전 기본값이나 노출된 비밀값을 사용 중이면 배포 전에 교체합니다. JWT 키를 교체하면 기존 액세스 토큰이 무효화됩니다.
- `JPA_DDL_AUTO=validate`인 DB에는 새 앱을 시작하기 전에 `docs/sql/auth-security-version.sql`, `docs/sql/auth-session-replay.sql`,
  `docs/sql/chat-history-access.sql`, `docs/sql/auth-session-cleanup.sql`을 순서대로 적용합니다. 마지막 스크립트는 앱을 중지한 상태에서 실행합니다.
  비밀번호나 사용자 등급이 바뀌면 이전 액세스·리프레시 토큰이 무효화되고 활성 채팅 연결이 종료됩니다.
  사용자 삭제 시에도 활성 채팅 연결을 종료합니다. 계정당 세션은 최대 5개이며, 초과 로그인 시 가장 먼저 발급된 세션이 종료됩니다.
  만료·무효화된 세션과 만료된 리프레시 토큰 재사용 기록은 주기적으로 정리합니다.
- 로그인 요청은 10분에 IP별 60회·같은 IP와 이메일 조합별 10회, 가입 인증메일은 IP별 30회로 제한합니다.
  인증번호 확인과 Google 로그인은 각각 IP별 60회, 토큰 갱신은 IP별 120회로 제한합니다. 비밀번호 변경과 Google 연동은
  각각 계정별 5회, 두 API를 합해 IP별 60회로 제한합니다. 모두 10분 기준입니다.
  이미 가입한 이메일로 인증메일을 요청하면 `409 DUPLICATE_EMAIL`을 반환합니다.
  Google 로그인·연동에는 `@dgsw.hs.kr` 이메일과 학교 Google Workspace 도메인이 필요합니다.
  제한은 서버 프로세스별로 적용됩니다. 프록시 뒤에서는 실제 접속 주소를 `X-Real-IP`로 덮어쓰는
  프록시의 직접 연결 IP를 `AUTH_TRUSTED_PROXY`에 설정합니다. 여러 IP는 쉼표로 구분하며, 설정된 프록시의 단일 IP 헤더만 신뢰합니다.
  설정을 비워두면 서버와 직접 연결한 상대의 IP를 사용합니다.
- Mailcow 내부 SMTP처럼 인증 없이 접속하도록 제한된 SMTP 경로에서는
  `MAIL_SMTP_AUTH=false`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_FROM`을 설정하고 `MAIL_USERNAME`과
  `MAIL_PASSWORD`를 비워도 됩니다. 기존 `SPRING_APPLICATION_JSON`에 SMTP 인증 옵션을 지정했다면
  중복 설정을 제거합니다. SMTP는 STARTTLS와 서버 이름 검증을 요구하므로
  사설 인증서를 쓰는 경우 JVM 신뢰 저장소를 유지해야 합니다.

- 세션 ID가 없는 이전 액세스 토큰은 배포 후 갱신 또는 재로그인이 필요합니다.
  채팅 초대는 생성자를 확인할 수 있는 그룹방에서만 가능합니다.
  브라우저 채팅은 `CORS_ALLOWED_ORIGINS`에 지정한 출처에서 연결합니다.
