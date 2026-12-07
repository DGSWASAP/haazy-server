-- Apply before starting a release that maps CommunityPostPhoto (MariaDB).
-- This is additive and leaves existing posts unchanged.
CREATE TABLE IF NOT EXISTS community_post_photos (
    id BIGINT NOT NULL AUTO_INCREMENT,
    post_id BIGINT NOT NULL,
    sort_order INT NOT NULL,
    image_bytes LONGBLOB NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_community_post_photo_order UNIQUE (post_id, sort_order),
    CONSTRAINT fk_community_post_photos_post FOREIGN KEY (post_id)
        REFERENCES community_posts (id) ON DELETE CASCADE
) ENGINE=InnoDB;
