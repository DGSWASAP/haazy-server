# 사진으로 게시글 초안 만들기

로그인한 사용자가 사진과 글 유형을 보내면 서버에서 선택한 AI 서비스가 한국어 제목·본문 초안을 만듭니다.
사용자가 초안을 확인·수정한 뒤 기존 게시글 등록 API로 저장합니다. 이 API는 게시글이나 사진을 DB에 저장하지 않습니다.

## 서버에서 서비스 선택

`src/main/java/com/haazy/org/backend/ai/config/AiConfiguration.java`의 한 줄에서 선택합니다.

```java
// 0: Google Gemini API, 1: OpenRouter API
public static final int MODE = 1;
```

- `MODE = 0`: Google Gemini API 호출
- `MODE = 1`: OpenRouter API 호출
- 다른 값은 서버 시작 시 오류로 처리

변경한 뒤 서버를 재빌드하고 다시 실행합니다. 화면이나 API 요청에서 서비스는 선택하지 않습니다.
선택한 서비스의 키가 없거나 호출이 실패하면 해당 오류를 반환하며 다른 서비스로 자동 전환하지 않습니다.
Google의 한도와 OpenRouter의 잔액은 각 서비스에서 별도로 관리되며 서로 합쳐지지 않습니다.

## API 키와 모델 설정

IntelliJ의 기존 실행 설정은 `src/main/resources/.env`를 읽으므로 아래 설정을 사용할 수 있습니다.
비밀 키는 앱이나 HTML에 넣지 않고 Git에 올리지 않습니다.

```dotenv
# MODE = 0: Google Gemini API
GEMINI_API_KEY=발급받은_Google_API_키
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_BASE_URL=https://generativelanguage.googleapis.com/v1beta

# MODE = 1: OpenRouter API
OPENROUTER_API_KEY=발급받은_OpenRouter_API_키
OPENROUTER_MODEL=google/gemini-3.5-flash-lite
OPENROUTER_BASE_URL=https://openrouter.ai/api/v1
```

키 발급: [Google AI Studio](https://aistudio.google.com/api-keys), [OpenRouter](https://openrouter.ai/settings/keys).
선택한 서비스의 키만 있으면 사용할 수 있습니다. 두 키는 서로 바꿔 쓸 수 없으며 Google 로그인용
`GOOGLE_CLIENT_ID`나 메일용 앱 비밀번호와도 다릅니다.
키나 모델 설정을 변경한 뒤 서버를 재시작합니다. 선택한 서비스의 키가 없으면 초안 생성은 `503 AI_UNAVAILABLE`을 반환합니다.
Google AI Pro 구독과 API 할당량·결제는 별도이며 OpenRouter도 모델·계정·제공자별 호출 제한이 있습니다.

기본 모델은 양쪽 모두 Gemini 3.5 Flash-Lite입니다. OpenRouter 쪽 모델은 `google/`가 붙은 ID를 사용합니다.
`OPENROUTER_MODEL`에 이미지 입력을 지원하는 다른 모델을 지정할 수 있습니다.
기본 OpenRouter 모델은 유료이므로 호출하면 해당 계정의 크레딧을 사용합니다.
기존 `AI_MODEL`, `AI_BASE_URL`은 읽지 않습니다. Google 모델 설정은 기존 `GEMINI_*` 이름을 유지합니다.

Google은 `/models/{GEMINI_MODEL}:generateContent`에 `inlineData` 이미지를 전달하며 `x-goog-api-key`로 인증합니다.
OpenRouter는 `/chat/completions`에 `image_url` 데이터를 전달하며 Bearer 키로 인증합니다.
API 키를 URL이나 브라우저에 넣지 않습니다. Google은 `thinkingLevel: minimal`, OpenRouter는
`reasoning.effort: minimal`과 `exclude: true`를 사용합니다. 서비스·모델에 따라 사고 수준의 동작은 다를 수 있습니다.
내부 사고 부분을 제목·본문으로 사용하지 않습니다.

생성 출력 한도는 양쪽 모두 4096토큰입니다. 제목은 40자 이내, 본문은 2~4문장·500자 이내를 목표로 요청하고,
실제 허용 길이는 기존과 같이 제목 100자·본문 2000자로 검증합니다.
출력 한도에 도달해 응답이 끊기면 불완전한 JSON을 초안으로 사용하지 않습니다.
제목과 본문은 각각 한글을 포함해야 하며, 중국어·일본어 문자나 한자가 섞인 결과는 사용하지 않습니다.
영문 브랜드명·모델명과 숫자는 허용합니다. 사진 속 외국어 표기는 필요한 내용만 한글로 풀어 쓰도록 지시합니다.
언어 검증에 실패한 첫 응답이 이미지 처리 시작 후 10초 안에 도착하면 동일한 서비스·모델로 한 번만 다시 작성합니다.
재작성에도 실패하거나 첫 언어 오류가 늦게 도착하면 `502 AI_INVALID_RESPONSE`를 반환합니다.
정상 응답에는 추가 호출이 없으며, 재작성 요청은 제공자의 사용량과 호출 횟수에 포함될 수 있습니다.

프롬프트는 AI와의 채팅 답변이 아니라 게시판에 바로 올릴 완성된 글을 작성하도록 지시합니다.
정보가 부족하면 확실한 내용만 쓰고, 작성자에게 추가 정보를 묻거나 수정 방법을 안내하는 문장은 넣지 않습니다.
메모에 없는 가격 문의·구매/판매 의사·맛·사용 경험도 지어내지 않도록 지시합니다.
분실물 제보나 심부름 도움처럼 게시판 독자에게 요청하는 문장과, 메모에 명시한 게시글용 질문은 허용합니다.
이 문체 규칙은 생성 지시이며, 응답의 모든 의도를 서버에서 의미 분석해 검증하는 것은 아닙니다.

글 유형은 요청의 안내 문구뿐 아니라 Google과 OpenRouter 양쪽의 서버 생성 지시에도 반영됩니다.
같은 사진이라도 선택한 유형에 따라 제목의 목적과 본문의 작성자 관점을 다르게 요청합니다.

| 유형 | 제목 방향 | 본문 방향 |
|---|---|---|
| COMMUNITY | 사진·메모의 중심 주제를 소개 | 보이는 특징·명시된 경험이나 질문 공유 |
| LOST | 물건을 찾습니다·찾아주세요 | 잃어버린 작성자의 관점에서 특징 설명과 발견 제보 요청 |
| FOUND | 물건 주인을 찾습니다·주웠습니다 | 주운 작성자의 관점에서 특징 설명과 주인의 응답 요청 |
| ERRAND | 요청 작업을 부탁드립니다·도와주실 분 | 메모에 있는 작업·조건을 독자에게 부탁 |

장소·시간·보관 장소·기한·비용은 메모에 있는 것만 사용합니다. 심부름의 구체적인 작업이 없으면
사진 속 대상과 관련한 일반적인 도움 요청만 작성하며, 구매나 전달 작업을 임의로 정하지 않습니다.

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
  "content": "사진과 같은 검은색 지갑을 찾고 있습니다. 발견하신 분은 댓글로 알려주세요."
}
```

제목은 1~100자, 본문은 1~2000자입니다. AI 결과는 틀릴 수 있으므로 반드시 확인합니다.
사진으로 알 수 없는 날짜·장소·소유자·보상금은 추측하지 않도록 지시합니다.
게시판 종류에 따른 categoryId, location, occurredDate, price 등 기존 등록 API의 필수 필드는 사용자가 별도로 입력해야 합니다.

전송 전 최대 변 길이 1024px로 축소하고 JPEG로 다시 인코딩하여 EXIF/GPS 등 원본 메타데이터를 제거합니다.
확장자나 요청 MIME만 신뢰하지 않고 실제 이미지 디코딩 결과를 검사합니다. HEIC/WebP/GIF 등은 JPEG/PNG로 변환한 후 사용합니다.
사진은 애플리케이션에서 영구 저장하지 않지만 선택한 AI 서비스로 전송됩니다.

## 오류

| 상태 | 코드 | 원인 |
|---|---|---|
| 400 | VALIDATION_FAILED | 이미지 필드 누락, 잘못된 글 유형, 메모 길이 등 |
| 400 | AI_INVALID_IMAGE | 비어 있거나 훼손된 이미지, 미지원 형식, 화소 제한 초과 |
| 401 | UNAUTHORIZED | 로그인 토큰 없음·만료·잘못된 토큰 |
| 413 | AI_IMAGE_TOO_LARGE | 이미지 5MiB 또는 전체 요청 6MiB 초과 |
| 422 | AI_CONTENT_REJECTED | 제공자의 콘텐츠 필터로 생성 거부 |
| 429 | AI_RATE_LIMITED | Haazy 사용자별 10초 간격 또는 서버 동시 요청 제한 |
| 429 | AI_PROVIDER_RATE_LIMITED | 선택한 서비스·모델의 호출 한도 초과. 해당 서비스에서 사용량 확인. 10초 후 해결된다는 의미는 아님 |
| 502 | AI_PROVIDER_ERROR | 제공자가 오류를 반환함 |
| 502 | AI_INVALID_RESPONSE | 빈 응답, 잘못된 JSON, 제목·본문 조건 위반 |
| 502 | AI_RESPONSE_INCOMPLETE | 출력 한도에 도달해 생성이 중단됨. Google의 MAX_TOKENS/CONTINUATION 또는 OpenRouter의 length 종료 |
| 503 | AI_UNAVAILABLE | 키 없음·잘못된 키·권한/지역/모델/요청 설정 문제·OpenRouter 잔액 부족·연결 불가 |
| 504 | AI_TIMEOUT | 외부 응답 시간 초과 |

두 서비스는 동일한 사용자별 10초 간격·서버 전체 동시 2건 제한과 이미지 검사·정제 단계를 사용합니다. 이미지가 잘못된 요청도 처리 제한을 소비할 수 있습니다.
`app.ai.min-request-interval`, `app.ai.max-concurrent-requests`로 조정할 수 있습니다.
제한은 현재 서버 프로세스 메모리 기준이며 여러 서버로 확장할 경우 공유 제한 저장소가 필요합니다.
연결 제한 시간은 5초, 읽기 제한 시간은 45초입니다. 자동 유료 모델 전환은 하지 않습니다.
언어 검증 오류에 대한 위의 1회 재작성을 제외하고 호출 한도·시간 초과·권한 오류 등은 자동 재시도하지 않습니다.
API 키·사진·제공자의 원본 오류 응답은 사용자 오류 메시지에 포함하지 않습니다.
HTTP 200 응답 이후 본문을 읽다가 시간 초과가 발생한 경우에도 `AI_TIMEOUT`으로 반환합니다.
`Photo draft provider timed out while reading response`는 본문 읽기 시간 초과이며,
`Photo draft response rejected (...)`는 수신한 응답의 구조·종료 사유·필드 검증 실패입니다.
로그에는 실패 구분과 예외 종류만 남기며 사진·초안 본문·API 키는 기록하지 않습니다.

## 운영 전 이용 조건

모델 자체와 이를 호스팅하는 API 서비스의 조건은 다릅니다.
Google Gemini API 이용약관은 API 사용자를 18세 이상으로 제한하고, 18세 미만 대상이거나
18세 미만이 접근할 가능성이 있는 웹사이트·앱·서비스에서의 사용도 제한합니다.
따라서 이번 연결 구현과 별개로, 고등학생이 사용하는 Haazy 운영에 적용할 수 있는지 먼저 확인해야 합니다.
OpenRouter를 사용해도 실제 모델 제공자의 약관은 별도로 확인해야 합니다.
Google 무료 서비스에는 입력·출력의 제품 개선 활용 및 검토 조건이 있으므로, 학생증·얼굴·연락처 등
개인정보나 기밀 정보가 담긴 사진을 무료 API의 실험 데이터로 전송하지 않습니다.

- [Gemini 3.5 Flash-Lite](https://ai.google.dev/gemini-api/docs/models/gemini-3.5-flash-lite)
- [OpenRouter Gemini 3.5 Flash Lite](https://openrouter.ai/google/gemini-3.5-flash-lite)
- [OpenRouter 이용약관](https://openrouter.ai/terms)
- [Gemini API 키 설정](https://ai.google.dev/gemini-api/docs/api-key)
- [Google API 사용량과 호출 한도](https://aistudio.google.com/usage)
- [Google Gemini API 이용약관](https://ai.google.dev/gemini-api/terms)

## 테스트

서버 테스트는 실제 사진을 메모리에서 생성하고 모의 HTTP 서버를 사용합니다.
인증, 이미지 검사·축소, 외부 요청 형식, 응답 검증, 호출 제한·오류 처리를 검사하며 실제 AI 비용은 발생하지 않습니다.
화면 테스트는 `node --test src/test/js/auth.test.cjs`로 실행합니다.
