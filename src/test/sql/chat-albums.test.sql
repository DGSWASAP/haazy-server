-- Run from docs/sql against an isolated MariaDB instance.
CREATE DATABASE haazy_album_migration_test;
USE haazy_album_migration_test;
CREATE TABLE chat_messages (id BIGINT PRIMARY KEY, content VARCHAR(1000) NOT NULL);
INSERT INTO chat_messages VALUES (1,'original');
SOURCE chat-albums.sql
SOURCE chat-albums.sql
CREATE TEMPORARY TABLE assertions (passed BOOLEAN NOT NULL CHECK (passed = TRUE));
INSERT INTO assertions SELECT COUNT(*)=1 FROM chat_messages
 WHERE id=1 AND content='original' AND content_deleted_at IS NULL;
INSERT INTO chat_album_photos (message_id,position_no,image_hash,image_bytes,byte_size,width,height)
 VALUES (1,2,REPEAT('a',64),X'0102',2,3,4);
INSERT IGNORE INTO chat_album_photos (message_id,position_no,image_hash,image_bytes,byte_size,width,height)
 VALUES (1,2,REPEAT('b',64),X'0102',2,3,4),(1,6,REPEAT('b',64),X'0102',2,3,4);
INSERT INTO assertions SELECT COUNT(*)=1 FROM chat_album_photos;
DELETE FROM chat_messages WHERE id=1;
INSERT INTO assertions SELECT COUNT(*)=0 FROM chat_album_photos;
SELECT COUNT(*) AS passed FROM assertions;
DROP DATABASE haazy_album_migration_test;
