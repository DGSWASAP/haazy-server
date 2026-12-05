# 게시판 최신순 인덱스

커뮤니티와 분실물 목록의 `created_at DESC, id DESC` 정렬에 `(created_at, id)` 인덱스를 사용합니다. 새 DB의 Hibernate 스키마 생성에는 두 인덱스가 포함됩니다. 기존 MariaDB에서는 두 테이블과 `created_at` 컬럼이 준비된 뒤 [board-list-indexes.sql](sql/board-list-indexes.sql)을 적용합니다.

1. `SHOW INDEX FROM community_posts`와 `SHOW INDEX FROM lost_items`로 같은 이름의 인덱스가 있으면 컬럼 순서가 `created_at, id`인지 확인합니다.
2. 테이블 크기와 여유 디스크를 확인하고 부하가 적은 시간에 스크립트를 실행합니다. 스크립트는 재실행 가능하며, `ALGORITHM=INPLACE LOCK=NONE`을 지원하지 않으면 실패합니다. 온라인 생성에도 시작과 종료 시 메타데이터 잠금 대기가 발생할 수 있습니다.
3. `SHOW INDEX`로 두 인덱스를 확인하고, `ORDER BY created_at DESC, id DESC LIMIT 20` 목록 쿼리를 `EXPLAIN`으로 확인합니다. 깊은 페이지에서는 기존 `OFFSET`만큼 인덱스 탐색이 필요합니다.
