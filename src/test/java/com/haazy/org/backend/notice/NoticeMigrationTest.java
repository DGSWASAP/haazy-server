package com.haazy.org.backend.notice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.util.UUID;

class NoticeMigrationTest {
    @Test
    void migrationCreatesTheTableAndCanBeRunAgain() throws Exception {
        String url = "jdbc:h2:mem:notice-sql-" + UUID.randomUUID() + ";MODE=MariaDB";
        try (var connection = DriverManager.getConnection(url, "sa", "");
                var sql = connection.createStatement()) {
            var script = new FileSystemResource("docs/sql/notices.sql");
            ScriptUtils.executeSqlScript(connection, script);
            sql.execute("insert into notices(author_id,title,content,created_at,updated_at)"
                    + " values(1,'제목','내용',current_timestamp,current_timestamp)");
            ScriptUtils.executeSqlScript(connection, script);
            try (var rows = sql.executeQuery("select count(*) from notices")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isEqualTo(1);
            }
        }
    }
}
