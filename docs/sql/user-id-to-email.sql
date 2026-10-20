-- 기존 MariaDB/MySQL users 테이블의 user_id를 email로 정리하는 후속 마이그레이션입니다.
-- user_id만 있거나, email만 있거나, 두 컬럼이 모두 있는 상태에서 재실행할 수 있습니다.

DELIMITER //

DROP PROCEDURE IF EXISTS migrate_users_user_id_to_email//
CREATE PROCEDURE migrate_users_user_id_to_email()
BEGIN
    DECLARE has_user_id INT DEFAULT 0;
    DECLARE has_email INT DEFAULT 0;
    DECLARE conflicting_rows BIGINT DEFAULT 0;
    DECLARE invalid_rows BIGINT DEFAULT 0;
    DECLARE duplicate_emails BIGINT DEFAULT 0;
    DECLARE unique_email_indexes INT DEFAULT 0;

    SELECT COUNT(*) INTO has_user_id
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'users'
       AND column_name = 'user_id';

    SELECT COUNT(*) INTO has_email
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'users'
       AND column_name = 'email';

    IF has_user_id = 0 AND has_email = 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'users.user_id and users.email are both missing';
    ELSEIF has_user_id = 1 AND has_email = 0 THEN
        ALTER TABLE users
            CHANGE COLUMN user_id email VARCHAR(254) NOT NULL;
    ELSEIF has_user_id = 1 AND has_email = 1 THEN
        SELECT COUNT(*) INTO conflicting_rows
          FROM users
         WHERE user_id IS NOT NULL
           AND TRIM(user_id) <> ''
           AND email IS NOT NULL
           AND TRIM(email) <> ''
           AND user_id <> email;

        IF conflicting_rows > 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'users.user_id and users.email contain conflicting values';
        END IF;

        UPDATE users
           SET email = user_id
         WHERE (email IS NULL OR TRIM(email) = '')
           AND user_id IS NOT NULL
           AND TRIM(user_id) <> '';

        ALTER TABLE users DROP COLUMN user_id;
    END IF;

    SELECT COUNT(*) INTO invalid_rows
      FROM users
     WHERE email IS NULL OR TRIM(email) = '';

    IF invalid_rows > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'users.email contains null or empty values';
    END IF;

    SELECT COUNT(*) INTO duplicate_emails
      FROM (
          SELECT email
            FROM users
           GROUP BY email
          HAVING COUNT(*) > 1
      ) AS duplicated;

    IF duplicate_emails > 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'users.email contains duplicate values';
    END IF;

    ALTER TABLE users
        MODIFY COLUMN email VARCHAR(254) NOT NULL;

    SELECT COUNT(*) INTO unique_email_indexes
      FROM (
          SELECT index_name
            FROM information_schema.statistics
           WHERE table_schema = DATABASE()
             AND table_name = 'users'
             AND non_unique = 0
           GROUP BY index_name
          HAVING COUNT(*) = 1
             AND MAX(column_name = 'email') = 1
      ) AS email_indexes;

    IF unique_email_indexes = 0 THEN
        ALTER TABLE users
            ADD CONSTRAINT uk_users_email UNIQUE (email);
    END IF;
END//

CALL migrate_users_user_id_to_email()//
DROP PROCEDURE migrate_users_user_id_to_email//

DELIMITER ;
