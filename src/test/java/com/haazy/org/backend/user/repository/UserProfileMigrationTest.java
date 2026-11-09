package com.haazy.org.backend.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class UserProfileMigrationTest {
    @Test
    void migrationIsRepeatableAndPreservesLegacyAccountAndEditedProfileData() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:profile-migration-" + UUID.randomUUID()
                + ";MODE=MariaDB", "sa", ""); var sql = connection.createStatement()) {
            sql.execute("create table users(id bigint primary key, email varchar(254), name varchar(50), password varchar(255))");
            sql.execute("create table errands(id bigint primary key, requester_id bigint, performer_id bigint, status varchar(20), created_at timestamp)");
            sql.execute("create table community_posts(id bigint primary key, user_id bigint)");
            sql.execute("insert into users values(1,'legacy@example.com','기존 회원','unchanged-hash')");
            var migration = new FileSystemResource("docs/sql/user-profile-details.sql");
            ScriptUtils.executeSqlScript(connection, migration);
            try (var result = sql.executeQuery("select * from users where id=1")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("avatar_id")).isEqualTo("default");
                assertThat(result.getString("introduction")).isEmpty();
                assertThat(result.getString("password")).isEqualTo("unchanged-hash");
            }
            sql.execute("update users set avatar_id='star',introduction='기존 소개' where id=1");
            ScriptUtils.executeSqlScript(connection, migration);
            try (var result = sql.executeQuery("select * from users where id=1")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("email")).isEqualTo("legacy@example.com");
                assertThat(result.getString("avatar_id")).isEqualTo("star");
                assertThat(result.getString("introduction")).isEqualTo("기존 소개");
            }
        }
    }
}
