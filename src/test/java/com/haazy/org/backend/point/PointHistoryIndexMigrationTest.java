package com.haazy.org.backend.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(properties = {
        "spring.datasource.url=${SECURITY_TEST_DB_URL}",
        "spring.datasource.driver-class-name=org.mariadb.jdbc.Driver",
        "spring.datasource.username=${SECURITY_TEST_DB_USER}",
        "spring.datasource.password=${SECURITY_TEST_DB_PASSWORD}",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MariaDBDialect"
})
@EnabledIfEnvironmentVariable(named = "SECURITY_TEST_DB_URL", matches = "jdbc:mariadb:.*")
@DirtiesContext
class PointHistoryIndexMigrationTest {
    private static final String NAME = "idx_point_transactions_user_created";
    private static final FileSystemResource SCRIPT = new FileSystemResource("docs/sql/point-history-index.sql");
    @Autowired DataSource dataSource;

    @Test
    void generatedAndLegacySchemasConvergeWithoutDuplicatingOrReplacingIndexes() throws Exception {
        try (var connection = dataSource.getConnection(); var sql = connection.createStatement()) {
            assertThat(columns(connection, NAME)).isEqualTo("user_id,created_at,id");
            sql.execute("alter table point_transactions rename index " + NAME + " to other_name");
            ScriptUtils.executeSqlScript(connection, SCRIPT);
            assertThat(columns(connection, NAME)).isNull();
            assertThat(columns(connection, "other_name")).isEqualTo("user_id,created_at,id");

            sql.execute("create index fixture_user_id on point_transactions(user_id)");
            sql.execute("drop index other_name on point_transactions");
            sql.execute("create index " + NAME + " on point_transactions(description)");
            assertThatThrownBy(() -> ScriptUtils.executeSqlScript(connection, SCRIPT))
                    .isInstanceOf(ScriptStatementFailedException.class).rootCause()
                    .isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("45000"));
            assertThat(columns(connection, NAME)).isEqualTo("description");

            sql.execute("drop index " + NAME + " on point_transactions");
            ScriptUtils.executeSqlScript(connection, SCRIPT);
            ScriptUtils.executeSqlScript(connection, SCRIPT);
            assertThat(columns(connection, NAME)).isEqualTo("user_id,created_at,id");
        }
    }

    private String columns(Connection connection, String index) throws Exception {
        try (var query = connection.prepareStatement("""
                select group_concat(column_name order by seq_in_index) from information_schema.statistics
                where table_schema = database() and table_name = 'point_transactions' and index_name = ?
                """)) {
            query.setString(1, index);
            try (var result = query.executeQuery()) {
                result.next();
                return result.getString(1);
            }
        }
    }
}
