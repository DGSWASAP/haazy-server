# User

사용자 가입·로그인, JWT 인증, 관리자 전용 사용자 관리 기능을 담당합니다.

## 패키지 구조

- `config`: Spring Security 설정
- `controller`: 사용자 및 관리자 API
- `dto`: API 요청·응답 DTO
- `entity`: `User` 엔티티와 사용자 등급
- `exception`: 비즈니스 예외와 공통 오류 응답
- `repository`: Spring Data JPA Repository
- `security`: JWT 생성·검증과 401/403 처리
- `service`: 사용자 관련 비즈니스 로직

## 사용자 등급

- `BRONZE`
- `SILVER`
- `GOLD`
- `VIP`
- `ADMIN`

신규 가입자의 기본 등급은 `BRONZE`입니다. JWT의 `grade` Claim은 Spring Security에서 `ROLE_{grade}` 형식의 권한으로 변환됩니다.

## 일반 사용자 API

### 회원가입

```http
POST /auth/user/signup
Content-Type: application/json

{
  "googleIdToken": "구글 로그인 callback에서 받은 credential",
  "password": "Password1!",
  "name": "홍길동",
  "nickname": "길동"
}
```

가입 요청은 아이디나 이메일 문자열을 받지 않고, Google ID token을 검증한 뒤 그 안의 이메일을 사용합니다.
비밀번호는 이 서비스에서 사용할 별도 비밀번호이며, 구글 비밀번호를 입력하면 안 됩니다.
가입 응답의 `email`이 로그인에 사용할 이메일입니다. Gmail과 Google Workspace 이메일을 지원합니다.
일반 외부 이메일로 만든 구글 계정은 허용하지 않습니다.
이미 가입된 이메일 또는 Google `sub`는 `409 DUPLICATE_EMAIL`을 반환하며 기존 계정을 자동 연결하지 않습니다.

### 구글 인증 설정 및 프런트엔드 연동

1. Google Cloud에서 웹 애플리케이션 OAuth Client ID를 생성하고 프런트엔드 주소를 승인된 JavaScript 출처에 등록합니다.
2. 서버 실행 환경에 `GOOGLE_CLIENT_ID=발급받은ID.apps.googleusercontent.com`을 설정합니다.
   별도 Client Secret은 필요하지 않습니다. 설정이 없으면 가입 요청은 `503 GOOGLE_AUTH_UNAVAILABLE`로 차단됩니다.
3. 배포 전 `docs/sql/google-email-signup.sql`을 기존 DB에 한 번 적용합니다.
   이 저장소에는 자동 마이그레이션 도구가 없으므로 SQL은 자동 실행되지 않습니다.
4. 프런트엔드에서 Google Identity Services 스크립트 `https://accounts.google.com/gsi/client`를 로드하고
   서버와 동일한 Client ID로 버튼을 초기화합니다.
5. 사용자가 구글 인증을 마치면 callback의 `credential`을 보관하고, 이름·닉네임·서비스 비밀번호를 입력받아 가입 API에 JSON으로 전송합니다.
   토큰은 로그나 URL에 넣지 않습니다. 만료되면 구글 인증을 다시 진행합니다.

```javascript
google.accounts.id.initialize({
  client_id: GOOGLE_CLIENT_ID,
  callback: ({ credential }) => {
    // 가입 폼 상태에 보관한 뒤 폼 제출 시 아래 요청을 수행합니다.
    setGoogleIdToken(credential);
  }
});
google.accounts.id.renderButton(document.getElementById('google-signup'), {
  type: 'standard', text: 'signup_with'
});

// 사용자가 가입 폼을 제출할 때 실행. 운영에서는 HTTPS를 사용합니다.
const response = await fetch(`${API_BASE_URL}/auth/user/signup`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ googleIdToken, password, name, nickname })
});
```

이 API는 JavaScript callback에서 호출하는 JSON API입니다. GIS의 HTML `login_uri` 리다이렉트 엔드포인트로 사용하지 않습니다.
서버의 `CORS_ALLOWED_ORIGINS`에도 실제 프런트엔드 주소를 설정합니다.
인증 시 Google 서명, 발급자, 대상 Client ID, 만료, `email_verified`를 확인합니다.
[Google 서버 토큰 검증 문서](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token)

기존 계정은 아이디·비밀번호로 계속 로그인할 수 있으며 로그인 요청의 기존 `userId` 필드도 호환됩니다.
내부 `users.user_id`에는 신규 계정의 이메일을 저장하고 `google_subject`에는 변경되지 않는 구글 계정 식별자를 저장합니다.
기존 JWT·관리자 API의 `userId` 명칭은 유지됩니다. 구글 이메일 변경 시 자동으로 계정을 이전하거나 재연결하지 않습니다.
가입 여부 확인은 `GET /auth/user/test?userId=haazy%40gmail.com`으로 호출합니다.

### 로그인

```http
POST /auth/user/login
Content-Type: application/json

{
  "email": "haazy@gmail.com",
  "password": "Password1!"
}
```

## 관리자 사용자 관리 API

`/auth/admin/**`는 JWT 인증이 필요하며 `ROLE_ADMIN`만 접근할 수 있습니다.

```http
Authorization: Bearer {accessToken}
```

### 사용자 등록

```http
POST /auth/admin/add
Content-Type: application/json

{
  "userId": "managed-user",
  "password": "Password1!",
  "name": "홍길동",
  "nickname": "길동",
  "grade": "SILVER"
}
```

- 성공: `201 Created`
- 로그인 아이디 중복: `409 Conflict`
- 비밀번호는 BCrypt로 암호화하여 저장합니다.

### 사용자 조회

```http
GET /auth/admin/search/{userId}
```

- 성공: `200 OK`
- 사용자 미존재: `404 Not Found`
- 비밀번호는 응답에 포함되지 않습니다.

### 사용자 수정

```http
PUT /auth/admin/revise/{userId}
Content-Type: application/json

{
  "nickname": "관리됨"
}
```

- 성공: `200 OK`
- 사용자 미존재: `404 Not Found`
- `name`, `nickname`, `grade` 중 수정할 필드만 전송하며, 빠진 필드는 기존 값을 유지합니다.
- 빈 문자열로 전송된 `name`, `nickname`도 기존 값을 유지합니다.
- `userId`와 비밀번호는 이 API에서 변경하지 않습니다.

### 사용자 삭제

```http
DELETE /auth/admin/delete/{userId}
```

- 성공: `204 No Content`
- 사용자 미존재: `404 Not Found`
- 관리자 본인 계정 삭제: `409 Conflict`
- 현재 `User` 엔티티에 삭제 플래그가 없으므로 Hard Delete를 사용합니다.

## 인증·인가 오류

- 토큰 없음, 만료 또는 잘못된 토큰: `401 Unauthorized`
- `ADMIN` 등급이 아닌 사용자의 관리자 API 접근: `403 Forbidden`

오류 응답은 공통 `ErrorResponse` 형식을 사용합니다.

```json
{
  "timestamp": "2026-09-01T12:00:00",
  "status": 403,
  "code": "FORBIDDEN",
  "message": "접근 권한이 없습니다.",
  "path": "/auth/admin/add"
}
```

## HTTP 응답 상태 코드

HTTP 상태 코드는 요청이 어떻게 처리되었는지를 나타냅니다. `200`, `201`, `204`는 오류가 아니라 성공을 의미합니다.

### `200 OK`

요청이 정상적으로 처리되었고 응답 Body가 있습니다.

- 로그인 성공
- 사용자 정보 수정 성공
- 일반적인 조회 및 수정 요청 성공

### `201 Created`

요청이 성공했고 새로운 데이터가 생성되었습니다.

- 회원가입 성공
- 관리자의 사용자 등록 성공

### `204 No Content`

요청이 정상적으로 처리되었지만 반환할 응답 Body가 없습니다.

- 사용자 삭제 성공
- `204` 응답에서 JSON Body가 없는 것은 정상입니다.

### `400 Bad Request`

요청 JSON이 잘못되었거나 필드 검증을 통과하지 못했습니다.

- 필수 필드가 비어 있음
- 비밀번호 길이 또는 형식이 잘못됨
- 존재하지 않는 `grade` 값을 전송함
- JSON 문법이 잘못됨
- 오류 코드: `VALIDATION_FAILED`

### `401 Unauthorized`

사용자 인증에 실패했습니다. 권한이 부족한 것과는 다르며, 서버가 요청자가 누구인지 확인하지 못한 상태입니다.

- `Authorization` 헤더가 없음
- JWT가 만료되었거나 잘못됨
- 로그인 아이디 또는 비밀번호가 일치하지 않음
- 오류 코드: `UNAUTHORIZED`, `INVALID_CREDENTIALS`

### `403 Forbidden`

인증은 성공했지만 해당 API를 사용할 권한이 없습니다.

- `ADMIN` 등급이 아닌 사용자가 `/auth/admin/**`에 접근함
- 오류 코드: `FORBIDDEN`

### `404 Not Found`

요청한 API 또는 데이터를 찾을 수 없습니다.

- 존재하지 않는 `userId`로 사용자 수정을 요청함
- 존재하지 않는 `userId`로 사용자 삭제를 요청함
- 존재하지 않는 URL로 요청함
- 오류 코드: `USER_NOT_FOUND`

### `409 Conflict`

요청 형식은 올바르지만 현재 데이터 상태와 충돌합니다.

- 이미 사용 중인 `userId`로 회원가입 또는 사용자 등록을 요청함
- 관리자가 본인 계정 삭제를 요청함
- 오류 코드: `DUPLICATE_USER_ID`, `SELF_DELETION_NOT_ALLOWED`

### `500 Internal Server Error`

서버가 예상하지 못한 예외로 요청을 처리하지 못했습니다.

- 서버 코드, DB 연결 또는 외부 시스템 문제 가능성이 있습니다.
- 클라이언트가 임의로 재시도하기 전에 서버 로그의 예외 원인을 확인해야 합니다.
- 오류 코드: `INTERNAL_SERVER_ERROR`

## 브라우저에서 간편 가입·로그인

서버 재시작 후 `http://localhost:8080/account/index.html`을 엽니다.

- 서버의 `GOOGLE_CLIENT_ID`를 자동으로 사용합니다. Client ID를 화면이나 콘솔에 입력할 필요가 없습니다.
- Google 버튼으로 인증하고 이름·닉네임·서비스 비밀번호를 입력하면 가입 요청이 자동 전송됩니다.
- 가입 성공 후 로그인 탭에 이메일이 자동 입력됩니다. 기존 계정도 로그인 탭을 사용할 수 있습니다.
- Google Cloud의 승인된 JavaScript 원본에 `http://localhost`와 `http://localhost:8080`을 등록해야 합니다.
- 기존 DB에는 앞서 안내한 `docs/sql/google-email-signup.sql` 적용이 필요합니다. 이 화면은 DB를 변경하지 않습니다.
- 이 페이지는 가입·로그인 확인용입니다. 로그인 토큰은 현재 페이지 메모리에만 두며, 새로고침하면 초기화됩니다.
  Swagger나 다른 화면으로 로그인 상태를 공유하지 않습니다.
- 공개 설정 API `GET /auth/user/google-config`는 공개 식별자인 Client ID만 반환합니다.
  실제 이메일과 Google 서명 검증은 기존 가입 API에서 수행합니다.
