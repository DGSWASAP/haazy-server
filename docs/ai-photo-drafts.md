# 사진으로 게시글 초안 만들기

로그인한 사용자가 사진과 글 유형을 보내면 Google Gemini API의 Gemma 4가 한국어 제목·본문 초안을 만듭니다.
사용자가 초안을 확인·수정한 뒤 기존 게시글 등록 API로 저장합니다. 이 API는 게시글이나 사진을 DB에 저장하지 않습니다.

## 서버 설정

[Google AI Studio](https://aistudio.google.com/api-keys)에서 발급한 Gemini API 키를 서버 실행 환경에 설정합니다. IntelliJ의 기존 실행 설정은
`src/main/resources/.env`를 읽으므로 해당 파일에 아래 항목을 추가할 수 있습니다.
비밀 키는 앱이나 HTML에 넣지 않고 Git에 올리지 않습니다.

```dotenv
GEMINI_API_KEY=발급받은_Google_API_키
GEMINI_MODEL=gemma-4-26b-a4b-it
GEMINI_BASE_URL=https://generativelanguage.googleapis.com/v1beta
```

설정 후 서버를 재시작합니다. API 키가 없으면 기존 서버 기능은 실행되고, 초안 생성 API만 `503 AI_UNAVAILABLE`을 반환합니다.
키는 사진 초안 생성용이며 Google 로그인용 `GOOGLE_CLIENT_ID`나 메일용 앱 비밀번호와 다릅니다.
`GEMINI_MODEL`과 `GEMINI_BASE_URL`은 위 값이 기본이므로 생략할 수 있습니다.
기존 `OPENROUTER_API_KEY`, `AI_MODEL`, `AI_BASE_URL`은 이 기능에서 더 이상 읽지 않습니다.
OpenRouter 키는 Google API 키로 사용할 수 없습니다. Google AI Pro 구독과 API 할당량·결제는 별도입니다.
Google API도 프로젝트·모델별 호출 한도가 있으므로 전환만으로 호출 제한이 없어지지는 않습니다.
기본 모델은 `gemma-4-26b-a4b-it`입니다. `GEMINI_MODEL=gemma-4-31b-it`로 다른 지원 모델을 선택할 수 있지만, 이번 연결 시험에서는 31B의 생성 응답이 지연되어 26B로 변경했습니다.

서버는 `/models/{GEMINI_MODEL}:generateContent`에 사진을 `inlineData`로 전달하고,
`x-goog-api-key` 헤더로 인증합니다. API 키를 URL이나 브라우저에 넣지 않습니다.
Gemma 4의 사고 기능은 `thinkingLevel: minimal`로 끄고 짧은 초안을 요청합니다.
Google 응답에서 `thought: true`인 내부 사고 부분은 제외하고 제목·본문 JSON만 검증합니다.
생성 출력 한도는 4096토큰입니다. 제목은 40자 이내, 본문은 2~4문장·500자 이내를 목표로 요청하고,
실제 허용 길이는 기존과 같이 제목 100자·본문 2000자로 검증합니다.
모델이 출력 한도에 도달해 응답이 끊기면 불완전한 JSON을 초안으로 사용하지 않습니다.

## 브라우저에서 확인

1. 서버를 실행한 뒤 `http://localhost:8080/account/index.html`에 접속합니다.
2. 기존 Haazy 계정으로 로그인합니다.
3. 로그인 완료 화면의 **사진으로 글 초안 만들기**에서 사진을 선택하거나 모바일 카메라로 촬영합니다.
4. 글 유형과 추가 메모(선택)를 입력하고 **사진으로 초안 만들기**를 누릅니다.
5. 제목·본문을 확인·수정하고 복사해 사용합니다. 자동 게시되지는 않습니다.

로그인 토큰과 초안은 현재 페이지 메모리에만 있으며 새로고침하면 초기화됩니다.
로그아웃하면 사진 선택·메모·초안을 지우고 진행 중인 브라우저 요청을 취소합니다.
브라우저 요청을 취소해도 이미 시작된 외부 AI 처리는 끝날 수 있습니다.
브라우저·기기에 따라 카메라 대신 파일 선택 화면이 표시될 수 있습니다.

## API

`POST /api/ai/post-drafts`

- 인증: `Authorization: Bearer {Haazy JWT}`
- Content-Type: `multipart/form-data` (앱에서 FormData 사용 시 boundary 헤더는 브라우저가 지정)
- 응답: `200 application/json`, `Cache-Control: no-store`

| 필드 | 필수 | 설명 |
|---|---|---|
| image | 예 | 실제 JPEG/PNG 이미지 한 장. 5MiB 이하, 2000만 화소 이하 |
| postType | 아니요 | COMMUNITY(기본), LOST, FOUND, ERRAND |
| context | 아니요 | 사용자 추가 메모. 최대 1000자 |

```json
{
  "title": "검은색 지갑을 찾습니다",
  "content": "사진과 같은 검은색 지갑을 찾고 있습니다. 분실 장소와 시간을 확인해 내용을 보완해주세요."
}
```

제목은 1~100자, 본문은 1~2000자입니다. AI 결과는 틀릴 수 있으므로 반드시 확인합니다.
사진으로 알 수 없는 날짜·장소·소유자·보상금은 추측하지 않도록 지시합니다.
게시판 종류에 따른 categoryId, location, occurredDate, price 등 기존 등록 API의 필수 필드는 사용자가 별도로 입력해야 합니다.

전송 전 최대 변 길이 1024px로 축소하고 JPEG로 다시 인코딩하여 EXIF/GPS 등 원본 메타데이터를 제거합니다.
확장자나 요청 MIME만 신뢰하지 않고 실제 이미지 디코딩 결과를 검사합니다. HEIC/WebP/GIF 등은 JPEG/PNG로 변환한 후 사용합니다.
사진은 애플리케이션에서 영구 저장하지 않지만 Google AI 서비스로 전송됩니다.

## 오류

| 상태 | 코드 | 원인 |
|---|---|---|
| 400 | VALIDATION_FAILED | 이미지 필드 누락, 잘못된 글 유형, 메모 길이 등 |
| 400 | AI_INVALID_IMAGE | 비어 있거나 훼손된 이미지, 미지원 형식, 화소 제한 초과 |
| 401 | UNAUTHORIZED | 로그인 토큰 없음·만료·잘못된 토큰 |
| 413 | AI_IMAGE_TOO_LARGE | 이미지 5MiB 또는 전체 요청 6MiB 초과 |
| 422 | AI_CONTENT_REJECTED | 제공자의 콘텐츠 필터로 생성 거부 |
| 429 | AI_RATE_LIMITED | Haazy 사용자별 10초 간격 또는 서버 동시 요청 제한 |
| 429 | AI_PROVIDER_RATE_LIMITED | Google 프로젝트·모델의 호출 한도 초과. AI Studio에서 사용량 확인. 10초 후 해결된다는 의미는 아님 |
| 502 | AI_PROVIDER_ERROR | 제공자가 오류를 반환함 |
| 502 | AI_INVALID_RESPONSE | 빈 응답, 잘못된 JSON, 제목·본문 조건 위반 |
| 502 | AI_RESPONSE_INCOMPLETE | 출력 한도에 도달해 생성이 중단됨. MAX_TOKENS 또는 CONTINUATION 종료 |
| 503 | AI_UNAVAILABLE | 키 없음·잘못된 키·권한/지역/모델/요청 설정 문제·연결 불가 |
| 504 | AI_TIMEOUT | 외부 응답 시간 초과 |

기본 제한은 사용자별 10초에 한 번, 서버 전체 동시 2건입니다. 이미지가 잘못된 요청도 처리 제한을 소비할 수 있습니다.
`app.ai.min-request-interval`, `app.ai.max-concurrent-requests`로 조정할 수 있습니다.
제한은 현재 서버 프로세스 메모리 기준이며 여러 서버로 확장할 경우 공유 제한 저장소가 필요합니다.
연결 제한 시간은 5초, 읽기 제한 시간은 45초입니다. 자동 유료 모델 전환이나 자동 재시도는 하지 않습니다.
API 키·사진·제공자의 원본 오류 응답은 사용자 오류 메시지에 포함하지 않습니다.
HTTP 200 응답 이후 본문을 읽다가 시간 초과가 발생한 경우에도 `AI_TIMEOUT`으로 반환합니다.
`Photo draft provider timed out while reading response`는 본문 읽기 시간 초과이며,
`Photo draft response rejected (...)`는 수신한 응답의 구조·종료 사유·필드 검증 실패입니다.
로그에는 실패 구분과 예외 종류만 남기며 사진·초안 본문·API 키는 기록하지 않습니다.

## 운영 전 이용 조건

Gemma 모델 자체와 이를 호스팅하는 API 서비스의 조건은 다릅니다.
Google Gemini API 이용약관은 API 사용자를 18세 이상으로 제한하고, 18세 미만 대상이거나
18세 미만이 접근할 가능성이 있는 웹사이트·앱·서비스에서의 사용도 제한합니다.
따라서 이번 연결 구현과 별개로, 고등학생이 사용하는 Haazy 운영에 적용할 수 있는지 먼저 확인해야 합니다.
무료 서비스에는 입력·출력의 제품 개선 활용 및 검토 조건이 있으므로, 학생증·얼굴·연락처 등
개인정보나 기밀 정보가 담긴 사진을 무료 API의 실험 데이터로 전송하지 않습니다.

- [Gemma의 Gemini API 지원 모델·사진 입력·사고 설정](https://ai.google.dev/gemma/docs/core/gemma_on_gemini_api)
- [Gemini API 키 설정](https://ai.google.dev/gemini-api/docs/api-key)
- [Google API 사용량과 호출 한도](https://aistudio.google.com/usage)
- [Google Gemini API 이용약관](https://ai.google.dev/gemini-api/terms)

## 테스트

서버 테스트는 실제 사진을 메모리에서 생성하고 모의 HTTP 서버를 사용합니다.
인증, 이미지 검사·축소, 외부 요청 형식, 응답 검증, 호출 제한·오류 처리를 검사하며 실제 AI 비용은 발생하지 않습니다.
화면 테스트는 `node --test src/test/js/auth.test.cjs`로 실행합니다.
