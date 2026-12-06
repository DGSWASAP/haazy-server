-- MariaDB 11.4, after point_transactions exists. Run both statements in one connection.
SELECT CASE
    WHEN COUNT(CASE WHEN leading_columns = 'user_id,created_at,id' AND usable = 1
                     AND created_direction = id_direction THEN 1 END) > 0
        THEN 'DO 0'
    WHEN COUNT(CASE WHEN index_name = 'idx_point_transactions_user_created'
                      OR leading_columns = 'user_id,created_at' THEN 1 END) > 0
        THEN 'SIGNAL SQLSTATE ''45000'' SET MESSAGE_TEXT = ''Review existing point_transactions indexes before creating the history index'''
    ELSE 'ALTER TABLE point_transactions WAIT 5 ADD INDEX idx_point_transactions_user_created (user_id, created_at, id), ALGORITHM=INPLACE, LOCK=NONE'
END INTO @point_history_ddl
FROM (
    SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS leading_columns,
           MIN(index_type = 'BTREE' AND ignored = 'NO' AND sub_part IS NULL) AS usable,
           MAX(CASE WHEN seq_in_index = 2 THEN collation END) AS created_direction,
           MAX(CASE WHEN seq_in_index = 3 THEN collation END) AS id_direction
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'point_transactions' AND seq_in_index <= 3
    GROUP BY index_name
) existing_indexes;
EXECUTE IMMEDIATE @point_history_ddl;
