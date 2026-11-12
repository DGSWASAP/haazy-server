package com.haazy.org.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

class ReportBlockMigrationTest {
    @Test
    void migrationKeepsReportsAndCleansBlockRelationsWhenAUserIsRemoved() throws Exception {
        String url = "jdbc:h2:mem:report-block-sql-" + UUID.randomUUID() + ";MODE=MariaDB";
        try (var connection = DriverManager.getConnection(url, "sa", "");
                var sql = connection.createStatement()) {
            sql.execute("create table users(id bigint primary key)");
            sql.execute("insert into users values(1),(2)");
            var script = new FileSystemResource("docs/sql/report-block.sql");
            ScriptUtils.executeSqlScript(connection, script);
            sql.execute(
                    """
insert into user_reports(reporter_id,request_id,target_type,target_id,target_author_id,reason,status,created_at)
values(1,'request','USER',2,2,'테스트 신고','PENDING',current_timestamp)
""");
            sql.execute(
                    "insert into user_blocks(blocker_id,blocked_id,created_at)"
                        + " values(1,2,current_timestamp)");
            ScriptUtils.executeSqlScript(connection, script);
            assertThatThrownBy(
                            () ->
                                    sql.execute(
                                            "insert into"
                                                + " user_blocks(blocker_id,blocked_id,created_at)"
                                                + " values(1,2,current_timestamp)"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(
                            () ->
                                    sql.execute(
                                            "insert into"
                                                + " user_blocks(blocker_id,blocked_id,created_at)"
                                                + " values(1,1,current_timestamp)"))
                    .isInstanceOf(SQLException.class);
            sql.execute("delete from users where id=2");
            try (var rows = sql.executeQuery("select count(*) from user_blocks")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isZero();
            }
            try (var rows = sql.executeQuery("select status,target_author_id from user_reports")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("PENDING");
                assertThat(rows.getLong(2)).isEqualTo(2);
            }
        }
    }
}
