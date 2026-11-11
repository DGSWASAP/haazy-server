-- MariaDB. Apply after errand-flow.sql and before starting this version with
-- JPA_DDL_AUTO=validate. Does not modify existing errands, holds, or ledger rows.
CREATE TABLE IF NOT EXISTS errand_photos (
    id BIGINT NOT NULL AUTO_INCREMENT,
    errand_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    image_hash VARCHAR(64) NOT NULL,
    byte_size BIGINT NOT NULL,
    width INT NOT NULL,
    height INT NOT NULL,
    image_bytes LONGBLOB NULL,
    deleted_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_errand_photo_request UNIQUE (errand_id, request_id),
    CONSTRAINT fk_errand_photos_errand FOREIGN KEY (errand_id)
        REFERENCES errands (id) ON DELETE CASCADE,
    CONSTRAINT chk_errand_photo_size CHECK (byte_size > 0 AND byte_size <= 5242880),
    CONSTRAINT chk_errand_photo_dimensions CHECK (width > 0 AND height > 0 AND width <= 2048 AND height <= 2048),
    CONSTRAINT chk_errand_photo_deletion CHECK (
        (deleted_at IS NULL AND image_bytes IS NOT NULL)
        OR (deleted_at IS NOT NULL AND image_bytes IS NULL)
    ),
    INDEX idx_errand_photos_active (errand_id, deleted_at, created_at, id)
);
