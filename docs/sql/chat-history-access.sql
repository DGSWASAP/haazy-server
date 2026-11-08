-- Apply before deploying the updated app. Legacy rooms keep their current members.
ALTER TABLE chat_rooms ADD COLUMN IF NOT EXISTS creator_email VARCHAR(254) NULL;

CREATE TABLE IF NOT EXISTS chat_room_join_cutoffs (
    chat_room_id BIGINT NOT NULL,
    participant_email VARCHAR(254) NOT NULL,
    joined_at DATETIME(6) NOT NULL,
    PRIMARY KEY (chat_room_id, participant_email),
    CONSTRAINT fk_chat_cutoff_room FOREIGN KEY (chat_room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE
);
