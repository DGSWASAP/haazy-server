package com.haazy.org.backend.settings;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;

class SettingsMigrationTest {
  @Test
  void migrationCreatesDefaultsAndUniqueRequestConstraintAndIsRerunnable() throws Exception {
    try (var c =
            DriverManager.getConnection("jdbc:h2:mem:settings-migration;MODE=MariaDB", "sa", "");
        var statement = c.createStatement()) {
      String sql = Files.readString(Path.of("docs/sql/settings-info.sql"));
      statement.execute(sql);
      statement.execute(sql);
      statement.execute("insert into notification_preferences(user_id) values (1)");
      try (var row =
          statement.executeQuery("select * from notification_preferences where user_id=1")) {
        assertThat(row.next()).isTrue();
        assertThat(row.getBoolean("push_enabled")).isTrue();
        assertThat(row.getBoolean("chat_enabled")).isTrue();
        assertThat(row.getBoolean("errand_enabled")).isTrue();
      }
      String insert =
          """
          insert into support_inquiries
          (user_id,request_id,title,content,status,created_at,updated_at)
          values(1,'same-request','문의','내용','OPEN',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
          """;
      statement.execute(insert);
      assertThatThrownBy(() -> statement.execute(insert)).isInstanceOf(java.sql.SQLException.class);
    }
  }
}
