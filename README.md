# haazy-server

## DB 마이그레이션

- 신규 DB: 현재 엔티티로 스키마를 생성한 뒤 `docs/sql/email-verification.sql`만 적용합니다.
  현재 스키마에는 `users.email`, `google_subject`, `naver_subject`가 이미 포함됩니다.
- 기존 DB: 아직 적용하지 않은 경우에만 `docs/sql/google-email-signup.sql`을 먼저 적용하고,
  `docs/sql/user-id-to-email.sql`, `docs/sql/email-verification.sql`, `docs/sql/naver-login.sql`
  순서로 적용합니다. 단발성 SQL은 이미 반영된 경우 건너뜁니다.

기존 `google-email-signup.sql`은 배포 이력을 보존하기 위해 수정하거나 재실행하지 않습니다.
`user-id-to-email.sql`은 `user_id`만 있는 상태, `email`만 있는 상태, 두 컬럼이 함께 있는
상태를 처리하며 재실행할 수 있습니다. 두 컬럼의 값이 충돌하거나 이메일 중복이 있으면
데이터 손실을 막기 위해 중단됩니다. 자세한 내용은 `src/main/java/com/haazy/org/backend/user/README.md`를 참고합니다.

## AI 사진 글쓰기

서버의 AiConfiguration.MODE 설정에 따라 Google API(0) 또는 OpenRouter API(1)로 사진 게시글 초안을 생성합니다.
로그인 후 `/account/index.html`에서 사용할 수 있습니다.
서비스 선택, API 키 설정과 API 사용법은 [AI 사진 글쓰기 안내](docs/ai-photo-drafts.md)를 참고하세요.
