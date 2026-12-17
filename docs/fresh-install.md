# 빈 MariaDB에 처음 설치하기

이 절차는 **테이블이 하나도 없는 전용 DB**에서만 사용한다. 기존 설치, 복구한 DB,
설치 중단으로 일부 테이블이 생긴 DB는 적용 이력과 실제 정의를 먼저 대조한다.
이 문서의 SQL은 앱 기동이나 배포 시 자동으로 실행되지 않는다.

## 1. 현재 엔티티로 스키마 생성

1. MariaDB 11.4의 빈 DB를 `utf8mb4`로 준비한다. [서버 설정](../README.md#인증-보안-설정)에 따라
   이 DB만 가리키는 `DB_URL`과 전용 계정, 환경별 JWT 키를 설정한다.
   `SELECT DATABASE();`와 `SHOW TABLES;`로 대상과 빈 상태를 확인한다.
2. 외부 요청과 다른 인스턴스를 중지한 상태에서 Java 21로 빌드한 실행 JAR 한 개를
   `JPA_DDL_AUTO=create-only`, `SPRING_SQL_INIT_MODE=never`로 한 번만 기동한다.
   DDL 오류 없이 기동된 것을 확인하고 종료한다. 생성 설정은 즉시 제거한다.
   `create`와 `create-drop`은 기존 테이블을 삭제할 수 있으므로 사용하지 않는다.
3. `SHOW CREATE TABLE categories;`와 `SELECT COUNT(*) FROM categories;`를 확인한다.
   현재 매핑은 `categories.id`를 직접 지정하는 기본 키로 만들며 `data.sql`은 비어 있다.
   `users.email`, `users.google_subject`, `email_verifications`는 이미 생성되어 있다.
   기존 DB용 `docs/sql` 파일을 순서대로 실행하거나 `lost-items.sql`만 따로 실행하지 않는다.
   후자는 카테고리 ID 자동 발급을 전제로 하며 기존 행도 갱신한다.

## 2. 카테고리 초기화

현재 웹과 앱은 새 심부름에 ID 1을 쓰고 커뮤니티 첫 선택지로 4, 1, 2를 제공한다.
두 서비스는 ID 존재 여부를 확인한다. 분실물은 `LOST` 목록에서 선택하며 서버가 유형도 확인한다.
아래는 이 조건을 만족하는 **신규 설치 예시**다. 1은 두 화면에서 사용할 수 있다.
커뮤니티 표시명과 분실물의 숫자 ID는 환경별로 정할 수 있다. 분실물 명칭은
[기존 분실물 SQL](sql/lost-items.sql)을 따른다. 기존 설치의 ID나 이름을 재배정하지 않는다.

쓰기 작업이 없는 상태에서 빈 테이블일 때만 다음 한 문장을 실행한다.
이미 한 행이라도 있으면 일부만 채워진 경우에도 삽입하지 않는다.

```sql
INSERT INTO categories (id, name, type)
SELECT seed.id, seed.name, seed.type
FROM (
    SELECT 1 AS id, '심부름' AS name, 'ERRAND' AS type
    UNION ALL SELECT 2, '카테고리 2', 'COMMUNITY'
    UNION ALL SELECT 4, '카테고리 4', 'COMMUNITY'
    UNION ALL SELECT 101, '전자기기', 'LOST'
    UNION ALL SELECT 102, '지갑·카드', 'LOST'
    UNION ALL SELECT 103, '가방', 'LOST'
    UNION ALL SELECT 104, '의류', 'LOST'
    UNION ALL SELECT 105, '문서·학생증', 'LOST'
    UNION ALL SELECT 106, '기타', 'LOST'
) AS seed
WHERE NOT EXISTS (SELECT 1 FROM categories);
```

`SELECT id, name, type FROM categories ORDER BY id;`로 예시 기준 9행과 한글 표시를 확인한다.
결과가 다르면 기동을 보류하고 초기화 이력을 확인한다. `JPA_DDL_AUTO=validate`(기본값)로
다시 기동한 뒤 분실물 카테고리 조회와 각 게시판의 정상 작성을 격리된 테스트 환경에서 확인한다.

## 3. 이관된 DB와 대조할 항목

`validate`는 카테고리 값, 인덱스, 외래 키 동작, 검사 제약의 일치까지 보장하지 않는다.
격리된 MariaDB 11.4에서 현재 매핑으로 생성한 DB와 합성 선행 테이블에 [가입 약관 이관](sql/signup-terms.sql)까지
적용한 DB가 모두 `validate`로 기동됐다. 두 DB의 40개 테이블과 307개 열 이름은 같았지만
다음 차이가 있었다. 기존 DB의 선행 정의에 따라 결과가 달라진다.

| 항목 | 확인할 차이 |
|---|---|
| 참조 | [댓글 부모](sql/community-replies.sql)의 연쇄 삭제와 [탈퇴 영수증 회원](sql/withdrawal-point-receipts.sql)의 삭제 제한은 이관 SQL에 있다. 새 매핑에는 채팅 메시지의 방 참조도 있다. |
| 검사 제약 | [신고 결과](sql/report-block.sql)의 상태·처리 정보 조합, 금액, 사진, 푸시 등의 SQL 제약이 새 매핑의 열거형 값 검사와 다르다. |
| 자료형 | [가입 인증](sql/email-verification.sql)의 시각은 초 단위이며 새 매핑은 마이크로초까지 저장한다. 열거형과 기본값도 각 테이블에서 확인한다. |
| 약관 동의 | `users.accepted_terms_version`은 양쪽 모두 `VARCHAR(64)`다. `users.terms_accepted_at`은 새 매핑에서 `DATETIME(6)`, [기존 설치 이관 SQL](sql/signup-terms.sql)에서 `TIMESTAMP(6)`이다. |
| 인덱스 | 세션·갱신 토큰 만료, 채팅 회원, 댓글 부모, 심부름 신청, 분실물·사진에 이관 SQL이 정의한 `idx_` 이름 10개가 새 매핑과 달랐다. `SHOW INDEX`로 열 순서와 동등한 키도 확인한다. |

신규 설치에서 두 약관 열이 이미 생성됐다면 이관 SQL을 다시 실행하지 않는다. `TIMESTAMP`는
DB 세션의 시간대에 따라 표시 시각이 바뀐다. `DATETIME`은 저장한 시각을 그대로 표시한다.
설치 간 동의 시각을 비교할 때는 `@@session.time_zone`과 실제 열 정의를 함께 확인한다.
격리 검증에서는 DB 세션을 UTC로 맞추고 [약관을 설정한 가입 화면](../README.md#가입-약관과-서버-내장-가입-화면)에서
동의한 버전과 가입 시각 범위가 모두 맞는지 확인했다. 표시 차이만으로 기존 시각을 일괄 변환하지 않는다.

DB 차원의 동일한 제약이 필요하면 서비스 개방 전에 `SHOW CREATE TABLE` 결과를 검토하고
별도 DDL 계획을 세운다. 기존 DB에는 이 문서를 이유로 데이터 보정이나 일괄 DDL을 적용하지 않는다.
