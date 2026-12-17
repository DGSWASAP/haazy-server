-- Run from docs/sql on a disposable MariaDB instance only.
CREATE DATABASE haazy_reply_migration_test;
USE haazy_reply_migration_test;
CREATE TABLE chat_messages (id BIGINT PRIMARY KEY, content VARCHAR(1000) NOT NULL);
INSERT INTO chat_messages VALUES (1,'original'), (9007199254740993,'original');
SOURCE chat-replies.sql
INSERT INTO chat_messages (id,content) VALUES (9007199254740994,'legacy');
INSERT INTO chat_messages VALUES (9007199254740995,'reply',9007199254740993);
SOURCE chat-replies.sql
CREATE TEMPORARY TABLE assertions (passed BOOLEAN NOT NULL CHECK (passed = TRUE));
INSERT INTO assertions SELECT COUNT(*)=3 FROM chat_messages WHERE reply_to_message_id IS NULL;
INSERT INTO assertions SELECT COUNT(*)=2 FROM chat_messages WHERE content='original';
INSERT INTO assertions SELECT COUNT(*)=1 FROM chat_messages WHERE reply_to_message_id=9007199254740993;
SELECT COUNT(*) AS passed FROM assertions;
DROP DATABASE haazy_reply_migration_test;
