# 모바일 푸시

Android와 iOS 앱은 Firebase SDK에서 받은 FCM 등록 토큰을 서버에 등록한다. 서버는 계정 전체와 기기별 수신 설정을 모두 확인한 뒤 발송한다.

## 앱 연결

앱 설치마다 UUID를 한 번 생성해 보관한다. 알림 권한을 확인하고 로그인 직후, 앱을 다시 열었을 때, Firebase 토큰이 갱신됐을 때 같은 UUID로 현재 토큰을 등록한다. 기기 등록에는 로그인 세션이 포함된 최신 JWT가 필요하다. 이전 형식의 JWT는 401 PUSH_LOGIN_REQUIRED를 반환하며 다시 로그인하면 된다.

| 메서드와 경로 | 요청 또는 응답 |
| --- | --- |
| PUT /api/push/devices/{installationId} | platform과 token을 전달한다. 등록·갱신 모두 200이다. |
| GET /api/push/devices | 본인 기기 목록을 조회한다. 빈 목록은 []다. |
| PATCH /api/push/devices/{installationId} | enabled, chatEnabled, errandEnabled 중 바꿀 값을 보낸다. |
| DELETE /api/push/devices/{installationId} | 기기 등록을 해제한다. 같은 요청을 반복해도 204다. |
| GET /api/users/me/notification-settings | 계정 전체 수신 설정을 조회한다. |
| PATCH /api/users/me/notification-settings | pushEnabled, chatEnabled, errandEnabled 중 바꿀 값을 보낸다. |

모든 경로는 Bearer 인증을 사용한다. 기기 등록 요청은 아래 형태다.

~~~json
{"platform":"ANDROID","token":"FCM_REGISTRATION_TOKEN"}
~~~

iOS는 platform을 IOS로 설정하고 Firebase SDK에서 받은 FCM 토큰을 사용한다. 기기 목록과 등록 응답에는 installationId, platform, registered, enabled, chatEnabled, errandEnabled, updatedAt, dispatchEnabled가 들어간다. registered는 현재 유효한 세션에 토큰이 등록됐는지, dispatchEnabled는 서버에서 발송을 켰는지 나타낸다.

계정과 기기 수신 설정의 초기값은 모두 true다. 값을 생략하거나 null을 보내면 현재 설정을 유지한다. 같은 토큰을 갱신해도 기기 수신 설정은 유지한다. 계정당 최대 10대까지 등록할 수 있다. 다른 계정의 활성 세션에 설치 ID나 토큰이 등록된 경우 409 PUSH_DEVICE_CONFLICT를 반환한다. 기존 계정에서 로그아웃한 뒤 새 계정으로 등록한다.

로그아웃, 리프레시 토큰 재사용 감지, 세션 정리로 로그인 세션이 삭제되면 연동된 기기 등록도 삭제된다. 정상적인 리프레시 토큰 회전은 같은 로그인 세션을 유지한다. 토큰을 바꾸거나 기기를 해제하면 기존 등록을 대상으로 한 대기 알림은 건너뛴다. 수신 설정을 껐다 켜면 변경된 종류의 기존 대기 알림을 건너뛴다.

## 알림 종류와 처리

| 사건 | 수신자 |
| --- | --- |
| 채팅 문자·사진 전송 | 발신자를 제외한 현재 참여자. 대화 이력에 남은 탈퇴·삭제 계정에는 새 알림을 만들지 않는다. 읽은 메시지와 삭제된 사진은 발송 전에 건너뛴다. |
| 심부름 신청 | 요청자 |
| 수행자 선정 | 선정된 수행자 |
| 완료·취소 요청, 검토 의견 | 상대 당사자 |
| 운영자 검토 이관 | 당사자 중 해당 동작을 한 사람을 제외한 회원. 기한 만료 이관 시 양측. |
| 심부름 완료·취소 확정 | 동작을 한 사람을 제외한 당사자. 선정 전 취소 시 신청 중이던 회원. |

서버는 채팅·심부름 변경과 알림 대기열을 같은 DB 트랜잭션에 저장한다. 커밋된 뒤 발송 작업에서 권한, 수신 설정, 읽음 상태와 진행 상태를 다시 확인한다. FCM 장애가 나도 이미 저장된 채팅과 심부름 처리 결과는 유효하다.

알림 미리보기에는 일반 안내 문구를 사용한다. 앱은 아래처럼 문자열 데이터가 있는 푸시를 받아 채팅이나 심부름을 연다.

~~~json
{
  "eventId": "9271fa55-3e74-4057-a83e-f97f2b8c706f",
  "recipientId": "7",
  "type": "CHAT_MESSAGE",
  "chatRoomId": "13",
  "messageId": "108"
}
~~~

심부름에는 errandId가 들어가며 신청·의견의 referenceId, 진행 요청의 actionId가 사건에 따라 붙는다. 앱에서 현재 로그인 회원과 recipientId를 비교한 뒤 인증된 API로 내용을 조회한다. Android는 haazy_updates 채널을 생성한다.

한 사건과 기기에 대해 발송 작업을 한 번 생성한다. 일시 장애와 호출 제한 응답은 Retry-After와 지수 백오프에 따라 최대 8회까지 시도한다. 24시간이 지난 알림은 만료한다. FCM이 UNREGISTERED를 반환하면 해당 요청에 사용한 토큰만 제거한다. FCM 접수 성공은 ACCEPTED로 저장한다. 타임아웃 직전에 FCM이 접수한 경우 다시 전송될 수 있으므로 Android 태그, APNs collapse ID와 앱의 중복 판별에 같은 eventId를 사용한다. [FCM 오류와 재시도](https://firebase.google.com/docs/cloud-messaging/error-codes)

발송을 시작하기 전에 작업자의 처리 기한만 지났다면 다음 작업자가 같은 `eventId`로 수신 조건과 시도 횟수를 다시 확인한다. 알림 자체의 유효 시간이 지났다면 `EXPIRED`, 유효한 작업에서 수신 조건이 바뀌었다면 `SKIPPED`로 기록한다.

재시도 대기 시간이 알림의 남은 유효 시간보다 길면 만료 시각부터 다음 작업 조회에서 `EXPIRED`로 정리한다. 발송 중 유효 시간이 끝나고 재시도 응답을 받으면 즉시 `EXPIRED`로 기록한다. 두 경우 모두 다시 전송하지 않는다.

마지막 등록 갱신으로부터 90일이 지난 기기와 만료 후 30일이 지난 알림 기록은 주기적으로 삭제한다.

## Firebase 설정과 배포

1. Firebase 프로젝트에 Android와 iOS 앱을 등록한다. iOS는 해당 앱의 APNs 인증 키를 Firebase에 설정한다. [Firebase iOS 앱 설정](https://firebase.google.com/docs/cloud-messaging/ios/get-started)
2. 서버가 Firebase Cloud Messaging HTTP v1을 호출할 수 있도록 프로젝트와 서버 자격 증명을 설정한다. PUSH_CREDENTIALS_FILE은 앱 프로세스에서 읽을 수 있는 서비스 계정 JSON 경로다. 이 값이 비어 있으면 Google Application Default Credentials를 사용한다. [FCM 서버 인증](https://firebase.google.com/docs/cloud-messaging/send/v1-api)
3. 현재 배포의 MariaDB에 채팅·심부름·설정 브랜치의 마이그레이션을 적용한 뒤 모바일 푸시 마이그레이션을 적용한다. 계정 수신 설정은 settings-info.sql에서 만든 테이블을 사용한다. [푸시 마이그레이션](sql/mobile-push.sql)
4. 현재 EC2 구성에서는 앱 컨테이너에 자격 증명 파일을 읽기 전용으로 마운트한다. 파일은 앱 사용자 UID 10001이 읽을 수 있도록 설정한다. 앱 환경에 PUSH_PROJECT_ID와 컨테이너 안의 PUSH_CREDENTIALS_FILE을 지정하고 PUSH_ENABLED=true로 발송을 켠다.
5. 두 플랫폼에서 전경, 백그라운드, 앱 종료 상태의 수신과 알림 탭 이동을 확인한다. 계정 전환과 로그아웃 직후에도 다시 확인한다.

PUSH_ENABLED 기본값은 false다. 서버 테스트는 H2 MariaDB 모드와 모의 FCM 서버를 사용한다. Swagger 명세는 서버의 /v3/api-docs/haazy에서 조회하며 테스트 산출물은 build/api-docs/haazy-mobile-push.json에 저장한다.
