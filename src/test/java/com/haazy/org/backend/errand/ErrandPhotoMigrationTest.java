package com.haazy.org.backend.errand;

import static org.assertj.core.api.Assertions.*;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class ErrandPhotoMigrationTest {
    @Test void migrationIsRepeatablePreservesPostsAndEnforcesPhotoConstraintsAndCascade() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:errand-photo-migration-" + UUID.randomUUID() + ";MODE=MariaDB", "sa", "");
             var sql = connection.createStatement()) {
            sql.execute("create table errands(id bigint primary key,status varchar(20) not null)");
            sql.execute("insert into errands values(1,'MATCHING'),(2,'COMPLETED')");
            var script = new FileSystemResource("docs/sql/errand-photos.sql");
            ScriptUtils.executeSqlScript(connection, script);
            String insert = "insert into errand_photos(errand_id,request_id,image_hash,byte_size,width,height,image_bytes,created_at) values(1,'key','hash',1,10,10,X'01',current_timestamp)";
            sql.execute(insert);
            ScriptUtils.executeSqlScript(connection, script);
            try (var result = sql.executeQuery("select count(*) from errand_photos")) {
                assertThat(result.next()).isTrue(); assertThat(result.getLong(1)).isEqualTo(1);
            }
            try (var result = sql.executeQuery("select status from errands where id=2")) {
                assertThat(result.next()).isTrue(); assertThat(result.getString(1)).isEqualTo("COMPLETED");
            }
            assertThatThrownBy(() -> sql.execute(insert)).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> sql.execute("update errand_photos set width=2049")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> sql.execute("update errand_photos set byte_size=5242881")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> sql.execute("update errand_photos set image_bytes=null")).isInstanceOf(SQLException.class);
            sql.execute("update errand_photos set image_bytes=null,deleted_at=current_timestamp");
            assertThatThrownBy(() -> sql.execute(insert)).isInstanceOf(SQLException.class);
            sql.execute("delete from errands where id=1");
            try (var result = sql.executeQuery("select count(*) from errand_photos")) {
                assertThat(result.next()).isTrue(); assertThat(result.getLong(1)).isZero();
            }
        }
    }
}
