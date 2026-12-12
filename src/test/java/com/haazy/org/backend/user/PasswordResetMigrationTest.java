package com.haazy.org.backend.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class PasswordResetMigrationTest {
    @Test
    void rerunKeepsTheChallengeAndPhysicalAccountDeletionRemovesIt() throws Exception {
        var script = new FileSystemResource("docs/sql/password-reset-codes.sql");
        String url = "jdbc:h2:mem:reset-migration-" + UUID.randomUUID() + ";MODE=MariaDB";
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var sql = connection.createStatement()) {
            sql.execute("create table users(id bigint primary key)");
            sql.execute("insert into users values(1)");
            ScriptUtils.executeSqlScript(connection, script);
            String insert = """
                    insert into password_reset_codes(user_id,code_hash,expires_at,failures,security_version)
                    values(1,'fixture',current_timestamp,2,3)
                    """;
            sql.execute(insert);
            ScriptUtils.executeSqlScript(connection, script);
            try (var rows = sql.executeQuery("select failures, security_version from password_reset_codes where user_id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(2);
                assertThat(rows.getLong(2)).isEqualTo(3);
            }
            assertThatThrownBy(() -> sql.execute(insert)).isInstanceOf(SQLException.class);
            sql.execute("delete from users where id=1");
            try (var rows = sql.executeQuery("select count(*) from password_reset_codes")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isZero();
            }
        }
    }
}
