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
  "userId": "haazy",
  "password": "Password1!",
  "name": "홍길동",
  "nickname": "길동"
}
```

### 로그인

```http
POST /auth/user/login
Content-Type: application/json

{
  "userId": "haazy",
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
