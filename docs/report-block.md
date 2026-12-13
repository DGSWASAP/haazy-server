# 신고와 회원 차단

신고 접수와 차단 설정은 각각 별도의 동작이다. 로그인 회원은 자신의 신고와 차단 목록을 조회할 수 있고, 관리자만 전체 신고를 검토하고 처리 결과를 남길 수 있다.

## 신고

모든 요청은 Bearer 인증을 사용한다. 회원 대상은 JWT로 결정한다.

| 요청 | 동작 |
| --- | --- |
| POST /api/users/me/reports | 대상과 사유를 접수하고 201 및 접수 ID를 반환한다. Location은 내 신고 상세 경로다. |
| GET /api/users/me/reports | 본인 신고 목록을 최신순으로 조회한다. |
| GET /api/users/me/reports/{id} | 본인 신고의 대상, 사유, 상태와 처리 시각을 조회한다. |
| GET /api/admin/reports | 관리자가 전체 신고를 조회한다. status 필터를 선택할 수 있다. |
| GET /api/admin/reports/{id} | 관리자가 신고 상세와 대상의 현재 텍스트 일부를 조회한다. |
| PATCH /api/admin/reports/{id} | 관리자가 처리 결과와 선택 메모를 기록한다. |

~~~json
{
  "requestId": "f38aef1e-ce96-4f18-87cb-425ed134a621",
  "targetType": "COMMUNITY_POST",
  "targetId": 42,
  "reason": "게시글 내용 검토를 요청합니다."
}
~~~

targetType은 USER, COMMUNITY_POST, COMMUNITY_COMMENT, ERRAND, LOST_ITEM, CHAT_MESSAGE 중 하나다. 대상 ID는 양의 JSON 정수이며 사유는 공백 제외 최대 1000자다. 같은 requestId로 같은 내용을 보내면 같은 접수 ID와 현재 상태를 반환한다. 내용을 바꿔 보내면 409 REPORT_REQUEST_CONFLICT다. 자기 자신이나 자신이 작성한 항목을 신고하면 400 REPORT_SELF_TARGET이다.

채팅 신고는 신고자가 해당 메시지를 볼 수 있어야 한다. 초대 전 메시지, 다른 대화의 메시지, 사라진 대상은 404 REPORT_TARGET_NOT_FOUND다. 타인의 신고 상세는 404 REPORT_NOT_FOUND로 응답한다. 관리자 상세는 해당 신고 대상의 텍스트를 최대 500자로 표시하며, 대상이 삭제되면 available이 false다. 신고 테이블은 식별자, 제출한 사유와 처리 이력을 보관한다.

처리 상태는 `PENDING`에서 `RESOLVED` 또는 `DISMISSED`로 바뀐다. 상태 없이 메모만 보내거나
`PENDING`과 함께 보내면 `400 VALIDATION_FAILED`이며 메모와 처리 이력을 저장하지 않는다.
`resolutionNote`는 선택 항목이다. 앞뒤 공백을 제거하기 전 최대 1,000자이며, 처리할 때 앞뒤 공백을
제거하고 생략 또는 `null`이면 빈 문자열로 기록한다. 관리자는 아래 형태로 처리한다.

~~~json
{"status":"RESOLVED","resolutionNote":"대상을 확인하고 처리를 완료했습니다."}
~~~

같은 처리 결과와 메모를 재전송하면 최초 처리 시각과 처리자 ID를 반환한다. 다른 결과나 메모로 이미 끝난 처리를 변경하려 하면 409 REPORT_ALREADY_PROCESSED다. 신고 처리에서 결과를 기록하며, 계정 제재는 운영자가 기존 관리 절차에서 판단한다.

## 회원 차단

| 요청 | 동작 |
| --- | --- |
| PUT /api/users/me/blocks/{userId} | 대상 회원을 차단하고 최초 등록 정보를 반환한다. 반복 등록은 같은 관계를 유지한다. |
| GET /api/users/me/blocks | 내가 차단한 회원의 ID, 닉네임, 아바타 ID와 차단 시각을 조회한다. |
| DELETE /api/users/me/blocks/{userId} | 내가 설정한 차단을 해제한다. 이미 해제한 차단은 204다. |

어느 한쪽이라도 차단 관계를 설정하면 양쪽의 새 1대1 대화·문의방 생성, 개인 문자·사진 전송과 새 심부름 신청·선정이 제한된다. REST는 403 INTERACTION_BLOCKED를 반환하고 STOMP는 개인 오류 큐로 같은 코드를 반환한다. 이미 저장된 메시지 조회와 그룹 채팅, 기존에 선정된 심부름의 완료·취소·운영자 검토·정산은 계속 이용할 수 있다. 발송 대기 중인 개인 채팅·신청 알림은 발송 시점의 차단 상태를 확인한다.

차단 목록은 내가 직접 등록한 관계만 반환한다. 서로 차단했다면 각 회원이 자신이 등록한 관계를 해제해야 개인 상호작용이 다시 가능하다. 자기 차단은 400이며 존재하지 않는 회원 ID는 404다. 차단과 새 매칭은 같은 회원 행 잠금을 사용한다.

목록 API의 page는 0부터 시작하며 size는 기본 20, 최대 100이다. 응답에는 content, page, size, totalElements, totalPages, hasNext가 들어간다. 빈 페이지의 content는 빈 배열이다.

## 적용과 검증

배포 전 MariaDB에 report-block.sql을 적용한다. 기존 신고 이력을 보존하고 회원이 제거되면 해당 회원의 차단 관계를 함께 정리한다. [DB 마이그레이션](sql/report-block.sql)

관리자 JWT로 /v3/api-docs/haazy에서 명세를 조회할 수 있다. 통합 테스트에서 만든 Swagger 파일은 build/api-docs/haazy-report-block.json에 저장한다. 테스트 DB는 H2 MariaDB 모드다.
