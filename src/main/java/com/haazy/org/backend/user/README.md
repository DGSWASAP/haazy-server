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

## DB SQL 적용 순서

`docs/sql/google-email-signup.sql`은 이미 배포됐을 수 있는 기존 마이그레이션이므로
내용을 변경하거나 이미 적용한 DB에 다시 실행하지 않습니다.

### 신규 DB

현재 `User` 엔티티 기준으로 스키마를 생성하면 `users.email`, `google_subject`,
`naver_subject`가 처음부터 생성됩니다. 이 경우 `google-email-signup.sql`,
`user-id-to-email.sql`, `naver-login.sql`은 적용하지 않고 다음만 적용합니다.

1. `docs/sql/email-verification.sql`

### 기존 DB

다음 순서로 적용합니다. 이미 적용한 단발성 SQL은 건너뜁니다.

1. `docs/sql/google-email-signup.sql` — 아직 `user_id`만 있고 이 SQL을 적용한 적이 없는 DB에만 1회 적용
2. `docs/sql/user-id-to-email.sql` — 모든 기존 DB에 적용; `user_id`/`email` 어느 상태에서도 재실행 가능
3. `docs/sql/email-verification.sql` — 이메일 인증 테이블이 없는 경우 적용
4. `docs/sql/naver-login.sql` — `naver_subject`가 없는 경우 1회 적용

후속 `user-id-to-email.sql`은 두 컬럼이 함께 있으면 비어 있는 `email`에 `user_id`를
복사한 뒤 `user_id`를 제거하고, `email`의 `NOT NULL` 및 유니크 제약을 보장합니다.
두 컬럼에 서로 다른 값이 이미 들어 있거나 이메일 중복이 있으면 데이터 손실을 막기 위해
중단되므로 해당 데이터를 정리한 뒤 다시 실행합니다.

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
POST /auth/user/email-verification/send
Content-Type: application/json

{"email":"haazy@gmail.com"}
```

메일로 받은 숫자 6자리를 확인합니다.

```http
POST /auth/user/email-verification/confirm
Content-Type: application/json

{"email":"haazy@gmail.com","code":"123456"}
```

응답의 `verificationToken`은 15분 동안 한 번만 가입에 사용할 수 있습니다.

```http
POST /auth/user/signup
Content-Type: application/json

{
  "email": "haazy@gmail.com",
  "emailVerificationToken": "이메일 인증 완료 응답의 토큰",
  "password": "Password1!",
  "name": "홍길동",
  "nickname": "길동"
}
```

비밀번호는 이 서비스에서 사용할 별도 비밀번호이며, 구글 비밀번호를 입력하면 안 됩니다.
인증번호는 1분 동안 유효하고 5회까지만 확인할 수 있으며, 재발송은 1분 뒤 가능합니다.
이미 가입된 이메일은 `409 DUPLICATE_EMAIL`을 반환합니다.

### 인증 메일 설정

Gmail을 발송 계정으로 사용할 때 Google 계정에서 2단계 인증과 앱 비밀번호를 준비한 뒤 서버 실행 환경에 설정합니다.

```text
MAIL_USERNAME=발송할 Gmail 주소
MAIL_PASSWORD=Google 앱 비밀번호
MAIL_FROM=발송할 Gmail 주소
```

다른 SMTP 서버를 사용하면 `MAIL_HOST`와 `MAIL_PORT`도 설정합니다.
설정이 없거나 발송에 실패하면 `503 EMAIL_AUTH_UNAVAILABLE`을 반환합니다.
기존 DB에는 `docs/sql/email-verification.sql`을 한 번 적용해야 합니다.

### Google 간편 로그인

1. Google Cloud에서 웹 애플리케이션 OAuth Client ID를 생성하고 프런트엔드 주소를 승인된 JavaScript 출처에 등록합니다.
2. 서버 실행 환경에 `GOOGLE_CLIENT_ID=발급받은ID.apps.googleusercontent.com`을 설정합니다.
   별도 Client Secret은 필요하지 않습니다.
3. Google Identity Services callback의 credential을 아래 API로 보냅니다.

```http
POST /auth/user/google-login
Content-Type: application/json

{"googleIdToken":"Google callback의 credential"}
```

처음 연결하려면 Haazy 비밀번호로 로그인한 뒤 Bearer 토큰과 함께
`POST /api/users/me/social/google`에 `currentPassword`, `googleIdToken`을 보냅니다.
인증된 Google 이메일과 Haazy 가입 이메일이 일치해야 합니다.
연결된 계정만 Google 로그인 API를 사용할 수 있습니다.

### 네이버 간편 로그인

1. 네이버 개발자센터에서 애플리케이션을 등록하고 `네이버 로그인` API를 선택합니다.
2. 제공 정보에서 이메일 주소를 필수로 선택합니다.
3. Callback URL을 환경에 맞게 등록합니다.
   - 로컬: `http://localhost:8080/auth/user/naver/callback`
   - 배포: `https://서비스주소/auth/user/naver/callback`
4. 서버 실행 환경에 다음 값을 설정합니다.

```text
NAVER_CLIENT_ID=발급받은 Client ID
NAVER_CLIENT_SECRET=발급받은 Client Secret
NAVER_REDIRECT_URI=https://서비스주소/auth/user/naver/callback
```

처음 연결하려면 Haazy 비밀번호로 로그인한 뒤 Bearer 토큰과 함께
`POST /api/users/me/social/naver`에 `currentPassword`, `code`, `state`를 보냅니다.
인가 코드는 Haazy에 등록된 네이버 애플리케이션을 통해 발급받아야 하고,
클라이언트는 콜백의 `state`가 자신이 생성한 값과 일치하는지 확인해야 합니다.
연결 이후 모바일 로그인에서 사용하는 요청은 다음과 같습니다.

```http
POST /auth/user/naver-login
Content-Type: application/json

{"code":"네이버 인가 코드","state":"로그인 요청의 상태값"}
```

웹 팝업 로그인은 기존 서버 콜백을 통해 이미 연결된 계정으로 로그인합니다.
Client Secret은 브라우저로 전달하지 않습니다.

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
POST /auth/admin/users
Content-Type: application/json

{
  "email": "managed@example.com",
  "password": "Password1!",
  "name": "홍길동",
  "nickname": "길동",
  "grade": "SILVER"
}
```

- 성공: `201 Created`
- 이메일 중복: `409 Conflict`
- 비밀번호는 BCrypt로 암호화하여 저장합니다.

### 사용자 조회

```http
GET /auth/admin/users/{email}
```

- 성공: `200 OK`
- 사용자 미존재: `404 Not Found`
- 비밀번호는 응답에 포함되지 않습니다.

### 사용자 수정

```http
PATCH /auth/admin/users/{email}
Content-Type: application/json

{
  "nickname": "관리됨"
}
```

- 성공: `200 OK`
- 사용자 미존재: `404 Not Found`
- `name`, `nickname`, `grade` 중 수정할 필드만 전송하며, 빠진 필드는 기존 값을 유지합니다.
- 빈 문자열로 전송된 `name`, `nickname`도 기존 값을 유지합니다.
- `email`과 비밀번호는 이 API에서 변경하지 않습니다.

### 사용자 삭제

```http
DELETE /auth/admin/users/{email}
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
  "path": "/auth/admin/users"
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
- 이메일 또는 비밀번호가 일치하지 않음
- 오류 코드: `UNAUTHORIZED`, `INVALID_CREDENTIALS`

### `403 Forbidden`

인증은 성공했지만 해당 API를 사용할 권한이 없습니다.

- `ADMIN` 등급이 아닌 사용자가 `/auth/admin/**`에 접근함
- 오류 코드: `FORBIDDEN`

### `404 Not Found`

요청한 API 또는 데이터를 찾을 수 없습니다.

- 존재하지 않는 `email`로 사용자 수정을 요청함
- 존재하지 않는 `email`로 사용자 삭제를 요청함
- 존재하지 않는 URL로 요청함
- 오류 코드: `USER_NOT_FOUND`

### `409 Conflict`

요청 형식은 올바르지만 현재 데이터 상태와 충돌합니다.

- 이미 사용 중인 `email`로 회원가입 또는 사용자 등록을 요청함
- 관리자가 본인 계정 삭제를 요청함
- 오류 코드: `DUPLICATE_EMAIL`, `SELF_DELETION_NOT_ALLOWED`

### `500 Internal Server Error`

서버가 예상하지 못한 예외로 요청을 처리하지 못했습니다.

- 서버 코드, DB 연결 또는 외부 시스템 문제 가능성이 있습니다.
- 클라이언트가 임의로 재시도하기 전에 서버 로그의 예외 원인을 확인해야 합니다.
- 오류 코드: `INTERNAL_SERVER_ERROR`

## 브라우저에서 간편 가입·로그인

서버 재시작 후 `http://localhost:8080/account/index.html`을 엽니다.

- 서버의 `GOOGLE_CLIENT_ID`를 자동으로 사용합니다. Client ID를 화면이나 콘솔에 입력할 필요가 없습니다.
- 이메일 인증번호를 확인하고 이름·닉네임·서비스 비밀번호를 입력하면 가입 요청이 자동 전송됩니다.
- 가입 성공 후 같은 이메일의 Google 계정으로 간편 로그인할 수 있습니다.
- 가입 성공 후 같은 이메일의 네이버 계정으로도 간편 로그인할 수 있습니다.
- Google Cloud의 승인된 JavaScript 원본에 `http://localhost`와 `http://localhost:8080`을 등록해야 합니다.
- 기존 DB의 SQL 적용 순서는 이 문서의 `DB SQL 적용 순서`를 따릅니다.
- 이 페이지는 가입·로그인 확인용입니다. 로그인 토큰은 현재 페이지 메모리에만 두며, 새로고침하면 초기화됩니다.
  Swagger나 다른 화면으로 로그인 상태를 공유하지 않습니다.
- 공개 설정 API `GET /auth/user/google-config`는 공개 식별자인 Client ID만 반환합니다.
  Google 서명과 이메일은 Google 간편 로그인 API에서 검증합니다.


## 내 정보 관리 (마이페이지)

모든 요청에 `Authorization: Bearer {accessToken}`이 필요합니다. 사용자 ID는 JWT에서
가져오며 다른 회원의 ID를 지정하는 매개변수는 받지 않습니다.

| 메서드 | 경로 | 동작 | 성공 응답 |
|---|---|---|---|
| GET | `/api/users/me` | 본인 정보·포인트 조회 | 200, ID·이메일·이름·닉네임·등급·가입일·포인트 잔액 |
| PATCH | `/api/users/me` | 이름·닉네임 일부 수정 | 200, 수정된 본인 정보·포인트 잔액 |
| PATCH | `/api/users/me/password` | 현재 비밀번호 확인 후 변경 | 204, 본문 없음 |

이름과 닉네임은 최대 30자이며 앞뒤 공백을 제거합니다. 둘 중 최소 한 개 값을
보내야 하며 공백만 있는 값은 400입니다. 생략하거나 null로 보낸 필드는 유지됩니다.
이메일·등급·비밀번호·포인트 잔액·다른 회원의 ID는 프로필 수정으로 변경할 수 없습니다.

조회·수정 응답의 `pointBalance`는 본인의 포인트 적립·차감 내역을 합산한 현재 잔액입니다.
거래 내역이 없으면 `0`이며, 64비트 정수로 반환합니다. 별도 사용자 잔액 컬럼을 추가하지 않습니다.

```json
{
  "id": 1,
  "email": "student@dgsw.hs.kr",
  "name": "홍길동",
  "nickname": "길동",
  "grade": "BRONZE",
  "createdAt": "2026-11-05T21:00:00",
  "pointBalance": 3800
}
```

```json
{"nickname": "새별명"}
```

비밀번호 변경은 현재 비밀번호와 새 비밀번호를 함께 보냅니다. JWT 인증만으로는
변경할 수 없으며, 현재 비밀번호를 저장된 BCrypt 해시와 비교한 뒤 변경합니다.
현재 비밀번호가 다르면 400과 `INVALID_CURRENT_PASSWORD`를 반환하고 기존 값은
유지합니다. 새 비밀번호는 가입 정책과 같이 8~72자이며 영문·숫자·특수문자를
각각 포함해야 합니다. BCrypt 제한에 따라 UTF-8 인코딩 길이도 72바이트 이하여야 합니다.

```json
{"currentPassword": "Current1!", "newPassword": "NextPass2!"}
```

동시에 비밀번호 변경을 요청하면 사용자 행을 잠가 현재 비밀번호 확인과 변경을
같은 트랜잭션에서 처리합니다. 비밀번호 변경 후 기존 비밀번호 로그인은 거부됩니다.
이미 발급한 JWT의 만료/무효화 정책은 기존 동작을 따릅니다.

추가 DB 컬럼이나 운영 DB 마이그레이션은 필요하지 않습니다.

### 테스트

Java 21에서 `./gradlew test`로 실행합니다. `src/test/resources/application.yml`은
테스트 전용 H2 DB와 테스트 JWT 키를 사용하므로 운영 DB와 .env가 필요하지 않습니다.
마이페이지 검증에는 비인증 요청·비공개 필드 제외·본인만 수정·입력값 오류·암호화
저장·잘못된 현재 비밀번호·변경 후 로그인·동시 비밀번호 변경을 포함합니다.

## 모바일 앱 로그인 유지

이메일, Google, 네이버 SDK 로그인 응답에는 기존 액세스 토큰 필드와 함께
`refreshToken`이 포함됩니다. 앱은 리프레시 토큰을 iOS Keychain 또는
Android Keystore로 보호되는 저장소에 보관합니다.

- 앱을 다시 열었거나 액세스 토큰이 만료되면 `POST /auth/user/refresh`에
  `{"refreshToken":"..."}`을 보냅니다. Authorization 헤더는 필요하지 않습니다.
- 갱신에 성공하면 응답의 액세스 토큰과 리프레시 토큰을 사용합니다.
  이전 리프레시 토큰은 즉시 무효화됩니다. 앱에서 갱신 요청을 한 번에 하나만
  실행하고, 새 리프레시 토큰을 저장한 뒤 대기 중인 API 요청을 재개합니다.
- 리프레시 토큰은 발급 또는 마지막 갱신으로부터 30일간 유효합니다.
  갱신 요청이 `401 INVALID_REFRESH_TOKEN`을 반환하면 저장된 토큰을 지우고 로그인 화면을 표시합니다.
- 로그아웃할 때 같은 요청 본문으로 `POST /auth/user/logout`을 호출하고
  `204` 응답 후 앱의 토큰을 지웁니다. 해당 기기의 기존 액세스 토큰과 채팅 연결도 폐기됩니다.
- 이미 사용된 리프레시 토큰을 다시 제출하면 해당 세션이 폐기됩니다.
  갱신 요청은 동시에 하나만 실행하고 실패하면 같은 토큰을 반복 전송하지 않습니다.

배포 전에 MariaDB에 `docs/sql/refresh-sessions.sql`을 적용합니다.
만료된 세션은 `expires_at`을 기준으로 운영 DB에서 주기적으로 정리할 수 있습니다.
