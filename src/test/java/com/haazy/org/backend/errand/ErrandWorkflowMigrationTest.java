package com.haazy.org.backend.errand;

import static org.assertj.core.api.Assertions.*;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class ErrandWorkflowMigrationTest {
    @Test void preservesLegacyStatesAndPendingRequestsWhenRepeated() throws Exception {
        try(var c=DriverManager.getConnection("jdbc:h2:mem:workflow-migration-"+UUID.randomUUID()+";MODE=MariaDB","sa","");var s=c.createStatement()){
            s.execute("create table errands(id bigint primary key,status varchar(20) not null)");
            s.execute("insert into errands values(1,'MATCHING'),(2,'IN_PROGRESS'),(3,'COMPLETED'),(4,'CANCELLED')");
            var script=new FileSystemResource("docs/sql/errand-flow.sql");ScriptUtils.executeSqlScript(c,script);
            try(var r=s.executeQuery("select workflow_status from errands where id=2")){assertThat(r.next()).isTrue();assertThat(r.getString(1)).isEqualTo("IN_PROGRESS");}
            s.execute("update errands set workflow_status='COMPLETION_PENDING' where id=2");
            ScriptUtils.executeSqlScript(c,script);
            try(var r=s.executeQuery("select workflow_status from errands where id=2")){assertThat(r.next()).isTrue();assertThat(r.getString(1)).isEqualTo("COMPLETION_PENDING");}
            try(var r=s.executeQuery("select count(*) from errand_actions")){assertThat(r.next()).isTrue();assertThat(r.getLong(1)).isZero();}
            s.execute("insert into errand_applications(errand_id,applicant_id,active_key,status,message,created_at,updated_at) values(1,7,'1:7','APPLIED','신청',current_timestamp,current_timestamp)");
            assertThatThrownBy(()->s.execute("insert into errand_applications(errand_id,applicant_id,active_key,status,message,created_at,updated_at) values(1,7,'1:7','APPLIED','중복',current_timestamp,current_timestamp)"))
                    .isInstanceOf(java.sql.SQLException.class);
            s.execute("delete from errands where id=1");
            try(var r=s.executeQuery("select count(*) from errand_applications")){assertThat(r.next()).isTrue();assertThat(r.getLong(1)).isZero();}
        }
    }
}
