package com.haazy.org.backend.notification;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

class PushMigrationTest {
    @Test
    void migrationIsRepeatableAndSessionDeletionRemovesOnlyTheDeviceCredentials() throws Exception {
        String url = "jdbc:h2:mem:push-migration-" + UUID.randomUUID() + ";MODE=MariaDB";
        try (var connection = DriverManager.getConnection(url, "sa", "");
                var sql = connection.createStatement()) {
            sql.execute("create table users(id bigint primary key)");
            sql.execute(
                    "create table refresh_sessions(id bigint primary key, user_id bigint references"
                        + " users(id))");
            sql.execute("insert into users values(1)");
            sql.execute("insert into refresh_sessions values(2,1)");
            ScriptUtils.executeSqlScript(
                    connection, new FileSystemResource("docs/sql/settings-info.sql"));
            sql.execute(
                    "insert into notification_preferences(user_id,push_enabled) values(1,false)");
            var migration = new FileSystemResource("docs/sql/mobile-push.sql");
            ScriptUtils.executeSqlScript(connection, migration);
            sql.execute(
                    """
insert into push_devices(id,installation_id,user_id,session_id,platform,fcm_token,token_hash,binding_version,updated_at)
values(3,'install',1,2,'IOS','test-token','hash',1,current_timestamp)
""");
            sql.execute(
                    """
insert into push_notifications(id,event_id,event_key,recipient_id,kind,context_id,created_at,expires_at)
values(4,'event','chat:message:1',1,'CHAT_MESSAGE',1,current_timestamp,current_timestamp)
""");
            sql.execute(
                    """
insert into push_deliveries(notification_id,device_id,binding_version,account_epoch,device_epoch,state,next_attempt_at)
values(4,3,1,0,0,'PENDING',current_timestamp)
""");
            ScriptUtils.executeSqlScript(connection, migration);
            try (var settings =
                    sql.executeQuery(
                            "select push_enabled,chat_epoch from notification_preferences where"
                                + " user_id=1")) {
                assertThat(settings.next()).isTrue();
                assertThat(settings.getBoolean(1)).isFalse();
                assertThat(settings.getLong(2)).isZero();
            }
            assertThat(count(sql, "push_registry_lock")).isEqualTo(1);
            assertThat(count(sql, "push_devices")).isEqualTo(1);
            assertThatThrownBy(
                            () -> sql.execute("update push_devices set fcm_token=null where id=3"))
                    .isInstanceOf(SQLException.class);
            sql.execute("delete from refresh_sessions where id=2");
            assertThat(count(sql, "push_devices")).isZero();
            assertThat(count(sql, "push_deliveries")).isEqualTo(1);
            sql.execute("delete from push_notifications where id=4");
            assertThat(count(sql, "push_deliveries")).isZero();
        }
    }

    private long count(Statement sql, String table) throws SQLException {
        try (var result = sql.executeQuery("select count(*) from " + table)) {
            result.next();
            return result.getLong(1);
        }
    }
}
