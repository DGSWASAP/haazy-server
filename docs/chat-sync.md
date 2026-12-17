# 채팅 문의·읽음·재연결·사진 계약

`chat-sync`는 최신 `develop`의 채팅 보안·안정성 수정을 유지하면서 확장한 변경이다. 운영 배포 완료를 뜻하지 않는다. 모든 REST API는 Bearer JWT가 필요하며, STOMP는 CONNECT 헤더로 JWT를 검증한다. 응답·사진은 `Cache-Control: no-store`다.

## 사용자 식별과 기존 필드

- 새 앱은 **숫자 회원 ID**를 사용한다. 메시지 `senderId`와 `/api/users/me.id`를 비교하여 본인 메시지를 판별한다. 닉네임·기본 이미지 ID로 표시하며 실명은 사용하지 않는다.
- 호환 방 생성의 `participants`와 참여자 추가 요청의 `username`은 이메일을 받는다. 방 응답의 `participants`에는 탈퇴한 회원의 익명 식별자가 포함될 수 있다. 참여자 표시는 `members`, 본인 판별은 숫자 회원 ID를 사용한다.
- 메시지 응답의 `username`은 일반 메시지와 사진에서 빈 문자열이며, STOMP 시스템 안내에서만 `system`이다. 과거 메시지를 조회해도 이 필드에 발신자 이메일을 반환하지 않는다.
- 새 방·메시지의 참여/발신 ID는 서버가 정한다. REST 본문 또는 STOMP의 `username`으로 발신자를 위조할 수 없다. 방 멤버십은 이메일 대신 ID로 검사하므로 같은 이메일 재가입이 예전 대화를 상속하지 않는다.
- 발신자를 확인할 수 없는 과거 메시지는 `senderId: null`, `senderNickname: "발신자 정보 없음"`이다. 탈퇴·삭제된 발신자의 ID가 남아 있으면 해당 ID와 `senderNickname: "탈퇴한 사용자"`를 반환한다. 두 경우 모두 `senderAvailable: false`, `senderAvatarId: "default"`다. 클라이언트가 이메일로 발신자를 추정하지 않는다.
- 탈퇴 시 보존하는 대화 이력과 익명화 범위는 [회원 탈퇴 안내](withdrawal.md)를 따른다.

## 방 생성과 게시글 문의

| API | 요청·규칙 |
| --- | --- |
| POST `/api/chat/rooms/direct` | `{"recipientId": 12}`. 상대 ID로 일반 1:1 방을 열며 자기 자신은 불가 |
| POST `/api/chat/rooms/inquiries/errands/{id}` | 본문 없음. 게시글 작성자와 문의. 최초 생성은 `MATCHING`만 가능 |
| POST `/api/chat/rooms/inquiries/lost-items/{id}` | 본문 없음. 분실물 작성자와 문의. 최초 생성은 `SEARCHING`·`KEEPING`만 가능 |
| POST `/api/chat/rooms` | 호환: `{"name":"그룹 이름","participants":["a@dgsw.hs.kr","b@dgsw.hs.kr"]}` |
| POST `/api/chat/rooms/{id}/participants` | 호환: `{"username":"invite@dgsw.hs.kr"}`. 그룹방 생성자만 초대. 일반 1:1방은 `403 CHAT_DIRECT_INVITE_NOT_ALLOWED` |

일반 1:1은 정렬한 두 회원 ID, 문의방은 게시글 종류·ID와 두 회원 ID를 유니크 키로 사용한다. 두 회원을 ID 순서로 잠그고 기존 키를 확인하므로 양방향·동시 생성에서도 같은 방을 반환한다. 문의방의 상대는 서버가 게시글 작성자로 결정하며 요청에서 다른 상대를 지정할 수 없다. 작성자 자신의 글 문의는 `403`이다.

서로 다른 게시글의 문의방과 일반 1:1 방은 별개다. 같은 문의방이 이미 있으면 게시글 완료 이후에도 재사용하고 기존 대화에서 계속 연락할 수 있다. 글 삭제 뒤에는 문의 생성 경로가 `404`여도 기존 방의 참여자는 방 ID로 대화에 접근할 수 있다. 문의는 신청·수행자 선정·포인트 보관·정산을 실행하지 않는다.

호환 생성은 정규화 이메일로 등록된 회원을 확인하고 본인을 포함해 2~20명만 받는다. 이름은 공백 제외 필수·최대 100자다. 정규화 후 두 명이면 일반 1:1 방을 재사용한다. 일반 1:1방에는 초대할 수 없으며(`403 CHAT_DIRECT_INVITE_NOT_ALLOWED`) 여러 명이 대화하려면 기존 상대와 초대할 사람을 모두 넣어(본인 포함 3명 이상) 새 그룹방을 만든다(2명이면 1:1 방을 재사용한다). 1:1 대화를 상대 동의 없이 제3자에게 공개하지 않기 위해서다. 이전에 초대로 그룹이 된 방은 그룹방으로 유지된다. 게시글 문의방은 항상 1:1이며 추가 초대를 금지한다. 생성자 이메일·ID가 모두 없는 과거 방은 ID로 확인된 기존 참여자가 처음 초대할 때만 생성자로 기록한다. 초대 이메일은 최대 254자이며 반복 초대는 처음 정한 이력 범위를 유지한다.

기존 중복 1:1 방을 병합·삭제하지 않는다. 다음 일반 1:1 열기에서 가장 오래된 적합한 방에 유니크 키를 부여해 재사용하며 다른 과거 방과 메시지는 그대로 보존한다.

## 그룹방 수락형 초대

- 그룹 참여자가 `POST /api/chat/rooms/{id}/invitations`로 초대한다. 받는 사람이 수락하기 전에는 방에 추가하지 않는다. 같은 대상의 유효한 대기 건이 있으면 원래 초대를 돌려준다.
- 발신 측 대기 목록, 수신 측 알림함과 미리보기, 결정, 푸시 발송은 대기 초대의 저장된 만료 시각 **직전까지**만 유효하다. 초대한 회원이 방에 남아 있고 두 회원 모두 활동 중이어야 한다. 탈퇴 후에도 대화 기록용 회원 ID가 보존되는 것과 구분한다.
- 대기 중 만료되거나 초대자가 탈퇴하면 대기 목록과 수신 알림함에서 제외한다. 저장해 둔 미리보기·결정 경로에서는 `404 CHAT_INVITATION_NOT_FOUND`를 받는다. 남은 참여자는 새로 초대할 수 있다. 알림 배지 `newUntil`은 초대 유효 시각이 아니다.
- 이미 수락·거절한 기록은 기존 보관 기간과 조회 조건을 따른다. 결정 재시도는 처음과 같은 결과를 유지한다. 미리보기는 수락 후 현재 참여자에게만 제공하고 거절 후 참여자 목록은 비운다. 기존 이메일 방식 초대는 별도 경로다.

## 방·메시지 조회

| API | 목록 규칙 |
| --- | --- |
| GET `/api/chat/rooms/my/page?page=0&size=20` | 본인 대화방. page 최소 0, size 1~100. 최신 메시지 ID·방 ID 내림차순 |
| GET `/api/chat/rooms/{id}` | 참여 중인 방의 최신 상태·안 읽음·회원 표시 정보 |
| GET `/api/chat/rooms/{id}/messages/sync?afterId=0&size=50` | 서버 메시지 ID 오름차순. size 1~100. ID는 해당 방에서 본인이 볼 수 있는 위치여야 함 |
| GET `/api/chat/rooms/{id}/messages/lookup?ids=1,2` | 이미 받은 메시지 1~100개의 최신 상태. 입력 순서·ID 중복 제거 |
| GET `/api/chat/rooms/my` | 호환: 본인 방 전체 배열 |
| GET `/api/chat/rooms/{id}/messages` | 호환: limit 기본 500·최대 1000, beforeId 이전 메시지의 최신 페이지를 ID 오름차순 배열로 반환. 새 앱은 `/sync` 사용 |

방 페이지는 `content`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`다. 비어 있으면 `content: []`다. 각 방에는 다음을 추가한다.

- `participantIds`, `members`: 회원 ID·닉네임·이미지 ID·존재 여부·각 회원의 읽음 위치.
- `kind`: `DIRECT`, `GROUP`, `ERRAND`, `LOST_ITEM`, 그리고 `contextId`.
- `lastMessageId`, `lastMessage`: 마지막 메시지 위치·미리보기. 호출자가 볼 수 없는 초대 전 미리보기는 null.
- `unreadCount`: 본인이 볼 수 있는 전체 이력 중 읽음 위치 이후의 상대 메시지 수. 본인 메시지를 제외하며 페이지 크기와 무관하다.
- `lastReadMessageId`: 호출자의 서버 읽음 위치. 단순 조회로 변경하지 않는다.

`/sync`는 `content`, `nextCursor`, `hasMore`, `lastMessageId`다. 빈 결과에서는 입력 커서를 유지한다. `lastMessageId`는 최신 위치 참고값이고 `nextCursor`를 대신하지 않는다. 초대 전 메시지·사진은 조회·미리보기·안 읽음·읽음 확인에서 모두 제외한다. 새 초대는 그 시점의 마지막 메시지 ID를 경계로 사용하고, 과거 초대의 시간 경계도 보존한다.

메시지는 기존 필드와 함께 `senderId`, `senderNickname`, `senderAvatarId`, `senderAvailable`, `requestId`, `kind`(`TEXT`/`PHOTO`), `revision`, `photo`를 제공한다. `revision`이 큰 동일 메시지가 최신이다. 글 또는 사진 삭제 전 전파가 늦게 도착해도 큰 revision의 삭제 상태를 되돌리지 않는다.

## 문자 전송·재전송

REST: `POST /api/chat/rooms/{id}/messages`

```json
{"requestId":"302e228c-de69-4159-99f3-2902cb78e16d","content":"안녕하세요."}
```

문자는 공백 제외 필수·최대 1000자다. 앞뒤 공백은 저장 전 제거한다. 새 메시지마다 UUID를 만들고 HTTP 응답 유실·STOMP 재연결 후 재전송에도 같은 키를 사용한다. 같은 방·발신자·키의 동일 내용은 기존 메시지를 반환하고, 다른 내용·다른 메시지 종류는 `409 CHAT_REQUEST_CONFLICT`다. 다른 회원의 키와는 구분한다.

REST 문자·사진과 STOMP SEND는 회원별 동일 속도 제한 버킷(기본 초당 5개·버스트 10개)을 공유한다. HTTP 초과는 `429 CHAT_RATE_LIMITED`, STOMP 초과는 `Chat rate exceeded` 사유로 연결을 종료하므로 잠시 기다린 뒤 재연결한다. 연결 heartbeat·버퍼 한도·세션 재검증과 현재/참여 상태의 짧은 캐시는 기존 설정을 유지한다.

구버전의 requestId 생략은 허용하되 서버가 새 UUID를 만들므로 재전송 중복 방지를 보장하지 않는다. 새 앱은 반드시 UUID를 보낸다. 메시지 생성과 방의 최신 위치는 하나의 트랜잭션으로 저장한다. DB 확정 이후에만 실시간 전파하며 재전송은 새 메시지 이벤트를 만들지 않는다.

## 읽음

`PUT /api/chat/rooms/{id}/read`

```json
{"lastReadMessageId": 57}
```

본인이 화면에서 확인한 해당 방의 메시지 ID를 보낸다. 다른 방·미래·초대 전 ID는 `404`이며 임의로 안 읽음 수를 0으로 만들지 못한다. 같은/이전 위치 재전송과 여러 기기의 동시 읽음에서도 가장 큰 위치를 유지한다. 새 위치만 저장·전파하고 최초 반영한 `readAt`은 반복 호출로 바꾸지 않는다. 응답·전파는 `chatRoomId`, `readerId`, `lastReadMessageId`, `readAt`이다.

## WebSocket와 복구 순서

직접 WebSocket은 `/ws`, 브라우저 SockJS는 `/ws-sockjs`다. CONNECT 프레임에 `Authorization: Bearer ...`를 넣고 메시지 전송의 HTTP 헤더만으로 인증됐다고 가정하지 않는다.

| 동작 | STOMP 경로·본문 |
| --- | --- |
| 구독 | `/topic/chat.{id}` — 새 메시지 또는 글·사진 삭제 후 최신 메시지 |
| 구독 | `/topic/chat.{id}.reads` — 읽음 위치 |
| 구독 | `/user/queue/chat.acks` — 본인 메시지 저장/재전송 결과 |
| 구독 | `/user/queue/chat.errors` — 본인 전송의 오류 |
| SEND | `/app/chat.{id}` — REST와 같은 문자 JSON |

개인 큐는 다른 회원을 경로에 지정할 수 없다. 오류는 `code`, `message`, `chatRoomId`, `requestId`이며 구문 오류는 두 ID가 null일 수 있다. 전역 `/topic/chat.error`는 구독·전파하지 않는다. 구버전 개인 `/user/queue/chat.error`는 호환용 메시지 형식으로 유지하며 새 앱은 복수형 `/user/queue/chat.errors`를 사용한다. 같은 회원의 다른 기기에도 ack/error가 전달될 수 있으므로 앱은 requestId·방 ID로 자신의 보류 요청을 대조한다.

인증·비참여 구독·지원하지 않는 목적지 등 채널 단계 오류는 STOMP ERROR/연결 종료일 수 있다. 연결 만료·로그아웃·비밀번호/계정 보안 상태 변경에 따른 기존 연결 폐기 정책은 유지한다. 유효한 토큰으로 재연결하며 인증 갱신 정책은 기존 계약을 따른다.

새 연결 또는 재연결 시:

1. 유효한 토큰으로 CONNECT하고 개인 큐·현재 대화의 메시지/읽음을 구독한다.
2. 마지막 **REST 동기화 커서**부터 `/sync`를 `hasMore: false`까지 반복한다. WebSocket에서 본 가장 큰 ID로 REST 커서를 건너뛰지 않는다.
3. ID로 중복을 제거하고 동일 ID에서는 큰 revision을 반영한다. 메시지 수신 순서와 서버 ID가 동일하다고 가정하지 않는다.
4. 캐시한 글과 사진 메시지 ID를 `/lookup`에 최대 100개씩 보내 최신 삭제/revision을 반영한다. 삭제된 이미지 캐시를 폐기한다. 새 메시지 커서만으로 과거 글·사진 삭제를 찾는다고 가정하지 않는다.
5. 화면에 실제로 표시한 위치를 별도 `/read`로 확정한다.

현재 실시간 전파는 프로세스 내 SimpleBroker이며 다중 서버용 외부 브로커·기기 백그라운드 푸시는 포함하지 않는다. 저장 직후 프로세스가 종료되거나 연결이 끊겨 실시간 전파를 놓쳐도 저장 이력은 REST로 복구한다. ack는 DB 저장 결과이며 상대 기기의 수신/읽음을 보장하는 신호가 아니다.

## 답장 원문 연결

- 방 응답의 `replyReferenceSupported`가 참이면 글 전송과 사진 묶음의 캡션에 선택 항목 `replyToMessageId`를 보낼 수 있다. 글은 JSON 문자열, 묶음은 multipart 문자열로 전달한다. 값은 원문 메시지의 양의 BIGINT ID를 십진수로 표현한 문자열이다. JavaScript에서는 Number로 변환하지 않는다.
- 메시지의 `content`는 기존과 같이 평문 인용과 본문을 포함한다. 인용문은 사용자 입력이며 발신자 증명이나 권한 근거가 아니다. 서버는 방 잠금 안에서 원문이 같은 방에 있고 발신자가 열람할 수 있으며 글과 사진 모두 삭제되지 않았는지 확인한다. 동일한 요청 키로 다른 원문을 지정하면 충돌로 처리한다.
- 전송 결과, 실시간 알림, 이력과 조회 응답에 같은 원문 ID를 문자열로 반환한다. 답장 자체의 글이 삭제되면 ID를 내보내지 않는다. 예전 메시지와 일반 글은 값이 없으며 과거 인용문을 본문 비교로 연결하지 않는다.
- 원문 접근은 항상 열람자의 방 참여 및 이력 범위에 따른다. 기존 `GET /api/chat/rooms/{id}/messages?limit=100&beforeId=...`에 원문 ID에 1을 더한 배타적 커서를 사용하면 원문까지 최대 한 쪽을 얻는다. 마지막 ID가 원문과 다르거나 삭제 표시가 있으면 다른 행으로 대체하지 않는다. 원문 삭제가 이미 보낸 평문을 소급해서 지우지는 않는다.

### 답장 이관과 복구

1. MariaDB 11.4에서 기존 [chat-albums.sql](sql/chat-albums.sql)까지 완료했는지 확인한다. 채팅 쓰기를 잠시 멈추고 일관된 DB 백업을 별도 환경에 복원해 기존 행 수와 조회를 검증한다.
2. 새 서버를 시작하기 전에 [chat-replies.sql](sql/chat-replies.sql)을 적용한다. `SHOW CREATE TABLE chat_messages`로 `reply_to_message_id BIGINT NULL`과 이전 행의 NULL 보존을 확인한다. DDL은 암묵적으로 커밋된다. 실패 시 쓰기를 재개하기 전에 원인을 수정한 뒤 재실행하거나 검증한 백업을 복원한다.
3. 서버 전체를 먼저 교체하고 방 응답과 합성 계정의 답장 재조회를 점검한 다음 웹을 배포한다. 구버전 클라이언트는 계속 평문만 사용한다. 롤백은 웹과 서버 순으로 진행하고, 새 답장 관계 보존을 위해 nullable 열은 유지한다.
4. 격리된 빈 MariaDB에서만 `docs/sql`로 이동해 `mariadb --abort-source-on-error < ../../src/test/sql/chat-replies.test.sql`로 재적용, 구버전 쓰기와 64비트 ID 보존을 확인할 수 있다. 전용 테스트 DB를 만들고 제거하는 검사다.

## 글 삭제와 사진 묶음

- 방 응답의 `albumSupported`가 참일 때 사진 묶음을 사용할 수 있다. 기존 문자·단일 사진 요청도 계속 받는다.
- `POST /api/chat/rooms/{id}/albums`는 multipart로 UUID인 `requestId`, 선택한 순서대로 같은 이름을 반복한 `images` 1~5개와 선택 항목인 `content`를 받는다. JPEG·PNG 입력 합계 5 MiB, 장당 2천만 화소, 글은 정리 후 1,000자까지다. 파일을 모두 검사하고 전송 권한을 다시 확인한 뒤 메시지 한 건과 모든 바이트를 한 트랜잭션에 저장한다. 같은 방과 발신자의 동일 UUID 재시도는 정제된 사진 순서와 글이 전부 같아야 기존 메시지를 반환한다. 내용이 달라졌거나 삭제되면 `409`를 반환한다.
- 응답은 `PHOTO` 한 건이다. 첫 사진은 기존 `photo`, 나머지는 순서대로 `additionalPhotos`, 붙인 글은 `content`다. 추가 사진은 방에서 해당 메시지를 볼 수 있는 회원만 `GET /api/chat/rooms/{id}/messages/{messageId}/photo/{position}`으로 받는다. 순번은 2부터 시작한다. 사진 삭제는 전송 시각부터 20분까지 해당 메시지의 모든 이미지에 적용되고 남아 있는 글은 유지된다. 구버전 웹과 앱은 첫 사진만 표시하므로 기존 클라이언트에서 그 사진을 삭제해도 묶음 전체의 사진이 지워진다.
- `DELETE /api/chat/rooms/{id}/messages/{messageId}/text`는 방에서 메시지를 볼 수 있는 원 발신자가 전송 시각부터 20분까지 사용할 수 있다. `textDeleteUntil`은 UI용 Unix 밀리초이며 서버 시각으로 최종 확인한다. 글 또는 사진에 붙인 글을 `삭제된 메시지`로 덮어쓰고 `contentDeletedAt`을 기록하며 사진은 유지한다. 이미 삭제된 글은 권한 재검사 후 현재 상태를 반환한다. 삭제 시 한 번만 revision을 올리고 커밋 후 같은 ID로 전파한다. 이미 보낸 인용문과 별도 신고 기록은 변경하지 않는다.
- 이전 앱은 실시간 수신과 이력 재조회에서 삭제 문구를 읽지만 연결 복구 시 사진만 갱신한다. 오프라인 중 삭제된 글은 방을 다시 열기 전까지 남을 수 있다.

글과 사진의 삭제 기한은 같은 원본 전송 시각을 기준으로 한다. `textDeleteUntil`과 `photoDeleteUntil`은 각 부분이 남아 있을 때만 주어진다. 방 응답의 `serverTimeMs`로 단말 시계 차이를 보정할 수 있다. 서버가 해당 방 참여·열람 범위·발신자를 확인한 뒤 정확히 20분까지 허용한다. 이후 최초 삭제는 `403 CHAT_TEXT_DELETE_EXPIRED` 또는 `403 CHAT_PHOTO_DELETE_EXPIRED`로 거부한다. 이미 삭제한 부분의 재요청은 기한 후에도 같은 권한 검사 후 현재 상태만 반환한다. 한 부분을 삭제해도 다른 부분의 기한은 연장되지 않는다. 이 정책 변경에는 추가 스키마 변경이 없다.

### 이관과 복구

1. MariaDB 11.4에서 기존 `chat-sync.sql` 적용 상태와 `chat_messages.id`의 BIGINT 정의를 확인한다. 채팅 쓰기와 관련 계정 변경을 잠시 멈춘 뒤 일관된 전체 DB 스냅샷을 암호화해 보관한다. 별도 환경에 복원해 기존 메시지·사진 수와 조회를 확인하고 이관을 연습한다.
2. 서버를 교체하기 전에 [chat-albums.sql](sql/chat-albums.sql)을 적용한다. DDL은 암묵적으로 커밋된다. `SHOW CREATE TABLE`로 nullable `chat_messages.content_deleted_at`, `chat_album_photos`의 순번 제약·고유 키·외래 키를 확인한다. 부분 실패 시 쓰기를 멈춘 상태에서 원인을 해결하고 재실행한다. 필요하면 쓰기 재개 전에 검증한 백업으로 복구한다.
3. 모든 서버를 먼저 교체한 뒤 기존 글·사진 조회, 권한, 새 묶음 전송·삭제를 격리된 검증 환경에서 확인한다. 서버 혼용이 끝나면 쓰기를 재개하고 웹을 배포한다.
4. 문제가 생기면 웹을 먼저 되돌리고 새 스키마와 호환 서버를 유지한다. 구 서버는 사진 삭제 시 두 번째 이후의 바이트를 정리하지 못한다. 묶음 저장 이후에는 구 서버에 쓰기를 허용하거나 테이블을 삭제하지 않는다. 서버 복구가 필요하면 쓰기를 멈추고 현 상태도 별도 백업해 추가 데이터를 보존한 뒤 호환 버전으로 복구한다.

격리된 빈 MariaDB 인스턴스에서만 `docs/sql`로 이동한 후 `mariadb --abort-source-on-error < ../../src/test/sql/chat-albums.test.sql`로 재적용, 기존 데이터 보존, 제약과 연쇄 삭제를 확인한다. 전용 테스트 DB를 만들고 제거하는 검사다.

## 사진

| API | 규칙 |
| --- | --- |
| POST `/api/chat/rooms/{id}/photos` | multipart의 `requestId` UUID·`image` 필수. 사진 한 장을 메시지로 원자적 저장 |
| GET `/api/chat/rooms/{id}/messages/{messageId}/photo` | 참여·이력 권한을 확인한 뒤 JPEG 바이트 반환. Bearer 필요 |
| DELETE 같은 경로 | 발신자만 사진 바이트 삭제. 메시지/재전송 키는 보존 |

JPEG/PNG 실제 형식을 검사하며 원본 최대 5MiB·2000만 화소다. 기존 이미지 처리기를 재사용해 최대 변 2048px JPEG로 변환하고 방향을 보정하며 EXIF/GPS를 제거한다. 사진 디코딩 전에 참여 권한을 확인하고 저장 직전에 다시 검사한다. 파일·메시지를 함께 DB에 저장하므로 실패 시 미연결 파일이 남지 않는다. 영상·임의 파일·한 메시지의 여러 사진은 지원하지 않는다.

동일 UUID·동일 정제 이미지 재전송은 같은 메시지다. 다른 사진 또는 문자와의 키 충돌은 `409`다. 삭제 후에는 바이트를 비우고 `photo.url: null`, `deletedAt`, 증가한 revision을 반환한다. 반복 삭제는 같은 결과이고 이전 업로드 재전송으로 복원되지 않는다. 본인이 보낸 사진이어도 초대 전·다른 방의 메시지에는 접근할 수 없다.

## 오류·배포·검증

성공 쓰기/반복 호출은 `200`이며 오류는 공통 `ErrorResponse`다.

| HTTP | 대표 code |
| --- | --- |
| 400 | VALIDATION_FAILED, CHAT_MESSAGE_CONTENT_REQUIRED, INVALID_IMAGE |
| 401 | UNAUTHORIZED |
| 403 | FORBIDDEN |
| 404 | CHAT_ROOM_NOT_FOUND, CHAT_MESSAGE_NOT_FOUND, CHAT_PHOTO_NOT_FOUND, USER_NOT_FOUND, ERRAND_NOT_FOUND, LOST_ITEM_NOT_FOUND |
| 409 | CHAT_REQUEST_CONFLICT, CHAT_INQUIRY_NOT_AVAILABLE |
| 413 | IMAGE_TOO_LARGE |
| 429 | CHAT_RATE_LIMITED |

`chat-history-access.sql`·`chat-hardening.sql` 이후 **`docs/sql/chat-sync.sql`을 배포 전에 적용**한다. 채팅 생성·초대·전송과 사용자 삭제를 중단한 상태에서 실행하고 `JPA_DDL_AUTO=validate`로 시작한다. 회원 ID 멤버십·읽음/이력 경계·요청 키·사진·방 최신 위치를 추가하고 기존 이메일 길이를 254자로 확장한다. 운영 DB 적용·환경 파일 수정·커밋·푸시·배포는 이 구현 단계에서 수행하지 않는다.

과거 방은 회원 생성 시각이 방/초대 시각 이전인 유일한 현재 계정만 연결한다. 시각·이메일로 확인할 수 없는 참여자/발신자를 임의로 신규 계정에 연결하지 않는다. 작성자 이메일은 남아 있지만 ID를 확인할 수 없는 과거 그룹의 초대 권한을 다른 회원에게 넘기지 않는다. 이 데이터는 별도 확인이 필요하다. 변환 완료 표시를 남겨 SQL 재실행으로 재가입 계정을 재연결하거나 읽음 위치·초대 경계·기존 유니크 키를 초기화하지 않는다. 과거 중복 방·메시지는 삭제하지 않는다.

테스트는 H2 MariaDB 모드에서 REST·JPA·동시 요청·정산 무변경·초대 전 미리보기/사진 보호·같은 이메일 재가입·읽음 단조 증가·사진 원자성/삭제 재전송·SQL 재실행·Swagger를 검사한다. 실제 로컬 WebSocket으로 인증 발신자·재전송 ack·개인 오류·재연결 이력·읽음 전파를 확인한다. 실제 MariaDB 배포와 Android/iOS 백그라운드·종료 상태 검증은 별도다. 생성 명세는 `build/api-docs/haazy-chat-sync.json`이다.
