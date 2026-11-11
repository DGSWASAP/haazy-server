package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.*;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class ChatSyncMigrationTest {
    @Test void migrationPreservesHistoryCutoffsAndReadPositionsAndNeverRebindsRejoinedEmail() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:chat-migrate-"+UUID.randomUUID()+";MODE=MariaDB","sa","");var sql=connection.createStatement()) {
            sql.execute("create table users(id bigint primary key,email varchar(254),created_at timestamp)");
            sql.execute("create table chat_rooms(id bigint primary key,name varchar(100),created_at timestamp,creator_email varchar(254))");
            sql.execute("create table chat_room_participants(chat_room_id bigint,username varchar(50),primary key(chat_room_id,username))");
            sql.execute("create table chat_room_join_cutoffs(chat_room_id bigint,participant_email varchar(254),joined_at timestamp,primary key(chat_room_id,participant_email))");
            sql.execute("create table chat_messages(id bigint primary key,chat_room_id bigint,content varchar(255) not null,sender varchar(50) not null,created_at timestamp)");
            sql.execute("insert into users values(1,'owner@x.test',timestamp '2026-01-01 00:00:00'),(2,'peer@x.test',timestamp '2026-01-01 00:00:00'),(3,'invite@x.test',timestamp '2026-02-01 00:00:00'),(4,'rejoin@x.test',timestamp '2026-06-01 00:00:00')");
            sql.execute("insert into chat_rooms values(10,'group',timestamp '2026-03-01 00:00:00','owner@x.test'),(11,'old duplicate A',timestamp '2026-03-01 00:00:00','owner@x.test'),(12,'old duplicate B',timestamp '2026-03-01 00:00:00','peer@x.test')");
            sql.execute("insert into chat_room_participants values(10,'owner@x.test'),(10,'peer@x.test'),(10,'invite@x.test'),(10,'rejoin@x.test'),(10,'gone@x.test'),(11,'owner@x.test'),(11,'peer@x.test'),(12,'owner@x.test'),(12,'peer@x.test')");
            sql.execute("insert into chat_room_join_cutoffs values(10,'invite@x.test',timestamp '2026-04-01 00:00:00')");
            sql.execute("insert into chat_messages values(100,10,'old', 'owner@x.test',timestamp '2026-03-10 00:00:00'),(101,10,'unknown', 'gone@x.test',timestamp '2026-03-11 00:00:00'),(102,10,'new','peer@x.test',timestamp '2026-04-02 00:00:00'),(103,11,'duplicate history A','owner@x.test',timestamp '2026-04-02 00:00:00'),(104,12,'duplicate history B','peer@x.test',timestamp '2026-04-02 00:00:00')");
            var script=new FileSystemResource("docs/sql/chat-sync.sql");ScriptUtils.executeSqlScript(connection,script);
            try(var r=sql.executeQuery("select count(*) from chat_room_members where chat_room_id=10")) {r.next();assertThat(r.getInt(1)).isEqualTo(3);}
            try(var r=sql.executeQuery("select history_cutoff from chat_room_members where chat_room_id=10 and user_id=3")) {r.next();assertThat(r.getTimestamp(1).toLocalDateTime().toString()).startsWith("2026-04-01");}
            try(var r=sql.executeQuery("select sender_id from chat_messages where id=101")) {r.next();assertThat(r.getObject(1)).isNull();}
            sql.execute("update chat_room_members set last_read_message_id=102 where chat_room_id=10 and user_id=2");
            sql.execute("update chat_rooms set direct_key='direct:1:2' where id=11");
            sql.execute("delete from users where id=1");
            // Even a misleading legacy timestamp must not rebind an already migrated room.
            sql.execute("insert into users values(5,'owner@x.test',timestamp '2025-01-01 00:00:00')");
            ScriptUtils.executeSqlScript(connection,script);
            try(var r=sql.executeQuery("select count(*) from chat_room_members where user_id=5")) {r.next();assertThat(r.getInt(1)).isZero();}
            try(var r=sql.executeQuery("select last_read_message_id from chat_room_members where chat_room_id=10 and user_id=2")) {r.next();assertThat(r.getLong(1)).isEqualTo(102);}
            try(var r=sql.executeQuery("select sender_id from chat_messages where id=100")) {r.next();assertThat(r.getLong(1)).isEqualTo(1);}
            try(var r=sql.executeQuery("select count(*) from chat_messages")) {r.next();assertThat(r.getInt(1)).isEqualTo(5);}
            try(var r=sql.executeQuery("select kind,direct_key from chat_rooms where id=11")) {r.next();assertThat(r.getString(1)).isEqualTo("DIRECT");assertThat(r.getString(2)).isEqualTo("direct:1:2");}
            try(var r=sql.executeQuery("select count(*) from chat_rooms")) {r.next();assertThat(r.getInt(1)).isEqualTo(3);}
            assertThatThrownBy(()->sql.execute("update chat_rooms set direct_key='direct:1:2' where id=12")).isInstanceOf(java.sql.SQLException.class);
        }
    }
}
