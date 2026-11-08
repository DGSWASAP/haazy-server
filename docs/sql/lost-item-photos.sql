-- MariaDB. Apply after docs/sql/lost-items.sql and before starting this version
-- with JPA_DDL_AUTO=validate. This script does not change existing post statuses.
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS completed_at DATETIME(6) NULL AFTER updated_at;

CREATE TABLE IF NOT EXISTS lost_item_photos (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lost_item_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    image_hash VARCHAR(64) NOT NULL,
    byte_size BIGINT NOT NULL,
    width INT NOT NULL,
    height INT NOT NULL,
    image_bytes LONGBLOB NULL,
    deleted_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_lost_photo_request UNIQUE (lost_item_id, request_id),
    CONSTRAINT fk_lost_item_photos_item FOREIGN KEY (lost_item_id)
        REFERENCES lost_items (id) ON DELETE CASCADE,
    CONSTRAINT chk_lost_photo_size CHECK (byte_size > 0 AND byte_size <= 5242880),
    CONSTRAINT chk_lost_photo_dimensions CHECK (width > 0 AND height > 0 AND width <= 2048 AND height <= 2048),
    CONSTRAINT chk_lost_photo_deletion CHECK (
        (deleted_at IS NULL AND image_bytes IS NOT NULL)
        OR (deleted_at IS NOT NULL AND image_bytes IS NULL)
    ),
    INDEX idx_lost_photos_active (lost_item_id, deleted_at, created_at, id)
);
