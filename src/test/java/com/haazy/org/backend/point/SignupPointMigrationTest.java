package com.haazy.org.backend.point;

import static org.assertj.core.api.Assertions.*;
import com.haazy.org.backend.point.service.SignupPointEmailKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

public class SignupPointMigrationTest {
    @Test
    void migrationMarksLegacyAsUnknownWithoutCreditingAndPreservesPaidHistoryOnRerun() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:signup-migration-" + UUID.randomUUID() + ";MODE=MariaDB", "sa", "");
             var sql = connection.createStatement()) {
            // H2 lacks these MariaDB functions; expose equivalent UTF-8 SHA-256 and UTC time for the script.
            sql.execute("create alias SHA2 for 'com.haazy.org.backend.point.SignupPointMigrationTest.sha2'");
            sql.execute("create alias UTC_TIMESTAMP for 'com.haazy.org.backend.point.SignupPointMigrationTest.utcTimestamp'");
            sql.execute("create table users(id bigint primary key,email varchar(254))");
            sql.execute("create table point_transactions(id bigint primary key,user_id bigint,amount bigint)");
            sql.execute("insert into users values(1,' Legacy@DGSW.HS.KR '),(2,'other@example.com')");
            sql.execute("insert into point_transactions values(1,1,500)");
            var script = new FileSystemResource("docs/sql/signup-points.sql");
            ScriptUtils.executeSqlScript(connection, script);
            String hash = SignupPointEmailKey.of(" Legacy@DGSW.HS.KR ");
            try (var rows = sql.executeQuery("select email_hash,state,point_transaction_id from signup_point_grants")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo(hash);
                assertThat(rows.getString(2)).isEqualTo("HISTORY_UNKNOWN");
                assertThat(rows.getObject(3)).isNull();
                assertThat(rows.next()).isFalse();
            }
            sql.execute("update signup_point_grants set state='PAID',point_transaction_id=8,awarded_at=current_timestamp where original_user_id=1");
            ScriptUtils.executeSqlScript(connection, script);
            try (var rows = sql.executeQuery("select state,point_transaction_id from signup_point_grants where original_user_id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("PAID");
                assertThat(rows.getLong(2)).isEqualTo(8);
            }
            try (var rows = sql.executeQuery("select count(*),sum(amount) from point_transactions")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isEqualTo(1);
                assertThat(rows.getLong(2)).isEqualTo(500);
            }
            sql.execute("delete from users where id=1");
            try (var rows = sql.executeQuery("select count(*) from signup_point_grants")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getLong(1)).isEqualTo(1);
            }
            assertThatThrownBy(() -> sql.execute("insert into signup_point_grants(email_hash,state,original_user_id,created_at) values('" + hash + "','PAID',9,current_timestamp)"))
                    .isInstanceOf(java.sql.SQLException.class);
        }
    }

    @Test
    void fingerprintUsesOnlyNormalizedEmailAndIsNotRawEmail() {
        String hash = SignupPointEmailKey.of(" Student@DGSW.HS.KR ");
        assertThat(hash).isEqualTo(SignupPointEmailKey.of("student@dgsw.hs.kr"));
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(hash).isNotEqualTo(SignupPointEmailKey.of("other@dgsw.hs.kr"));
    }

    public static String sha2(String value, int bits) throws Exception {
        if (bits != 256) throw new IllegalArgumentException("Test supports SHA-256 only");
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
    public static LocalDateTime utcTimestamp(int precision) { return LocalDateTime.now(ZoneOffset.UTC); }
}
