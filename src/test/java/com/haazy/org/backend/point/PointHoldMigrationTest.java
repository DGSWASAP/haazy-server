package com.haazy.org.backend.point;

import static org.assertj.core.api.Assertions.*;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class PointHoldMigrationTest {
    @Test
    void migrationPreservesLedgerAndCanBeRepeatedWithoutFundingOldPosts() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:hold-migration-"+UUID.randomUUID()+";MODE=MariaDB","sa","");
            var sql=connection.createStatement()) {
            sql.execute("create table point_transactions(id bigint primary key,user_id bigint,amount bigint,description varchar(255),created_at timestamp)");
            sql.execute("insert into point_transactions values(1,7,500,'기존 잔액',current_timestamp)");
            var script=new FileSystemResource("docs/sql/point-holds.sql");
            ScriptUtils.executeSqlScript(connection,script);
            ScriptUtils.executeSqlScript(connection,script);
            try(var rows=sql.executeQuery("select amount,reference_key from point_transactions where id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isEqualTo(500);
                assertThat(rows.getString(2)).isNull();
            }
            try(var rows=sql.executeQuery("select count(*) from errand_point_holds")) {
                assertThat(rows.next()).isTrue();assertThat(rows.getLong(1)).isZero();
            }
            sql.execute("update point_transactions set reference_key='unique-ref' where id=1");
            assertThatThrownBy(()->sql.execute("insert into point_transactions(id,user_id,amount,reference_key) values(2,7,5,'unique-ref')"))
                    .isInstanceOf(java.sql.SQLException.class);
        }
    }
}
