ALTER TABLE categories ADD COLUMN IF NOT EXISTS name VARCHAR(100) NULL AFTER id;

UPDATE categories
SET name = CONCAT(type, '-', id)
WHERE name IS NULL OR TRIM(name) = '';

ALTER TABLE categories MODIFY COLUMN name VARCHAR(100) NOT NULL;

INSERT INTO categories (name, type)
SELECT '전자기기', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '전자기기' AND UPPER(type) = 'LOST');

INSERT INTO categories (name, type)
SELECT '지갑·카드', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '지갑·카드' AND UPPER(type) = 'LOST');

INSERT INTO categories (name, type)
SELECT '가방', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '가방' AND UPPER(type) = 'LOST');

INSERT INTO categories (name, type)
SELECT '의류', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '의류' AND UPPER(type) = 'LOST');

INSERT INTO categories (name, type)
SELECT '문서·학생증', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '문서·학생증' AND UPPER(type) = 'LOST');

INSERT INTO categories (name, type)
SELECT '기타', 'LOST'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = '기타' AND UPPER(type) = 'LOST');

CREATE TABLE IF NOT EXISTS lost_items (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    category_id BIGINT NULL,
    item_type VARCHAR(20) NULL,
    status VARCHAR(20) NULL,
    title VARCHAR(100) NOT NULL,
    content TEXT NOT NULL,
    location VARCHAR(255) NULL,
    occurred_date DATE NULL,
    occurred_time TIME NULL,
    characteristics VARCHAR(1000) NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id)
);

ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS category_id BIGINT NULL AFTER user_id;
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS item_type VARCHAR(20) NULL AFTER category_id;
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS occurred_date DATE NULL AFTER location;
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS occurred_time TIME NULL AFTER occurred_date;
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS characteristics VARCHAR(1000) NULL AFTER occurred_time;
ALTER TABLE lost_items ADD COLUMN IF NOT EXISTS updated_at DATETIME(6) NULL AFTER created_at;

SET @lost_category_id = (SELECT MIN(id) FROM categories WHERE UPPER(type) = 'LOST');

UPDATE lost_items
SET category_id = COALESCE(category_id, @lost_category_id),
    item_type = COALESCE(item_type, 'LOST'),
    status = COALESCE(status, 'SEARCHING'),
    location = COALESCE(NULLIF(location, ''), '장소 미입력'),
    created_at = COALESCE(created_at, CURRENT_TIMESTAMP(6)),
    occurred_date = COALESCE(occurred_date, DATE(created_at), CURRENT_DATE),
    updated_at = COALESCE(updated_at, created_at, CURRENT_TIMESTAMP(6));

ALTER TABLE lost_items MODIFY COLUMN category_id BIGINT NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN item_type VARCHAR(20) NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN status VARCHAR(20) NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN location VARCHAR(255) NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN occurred_date DATE NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN created_at DATETIME(6) NOT NULL;
ALTER TABLE lost_items MODIFY COLUMN updated_at DATETIME(6) NOT NULL;

CREATE INDEX IF NOT EXISTS idx_lost_items_user_id ON lost_items (user_id);
CREATE INDEX IF NOT EXISTS idx_lost_items_category_id ON lost_items (category_id);
CREATE INDEX IF NOT EXISTS idx_lost_items_type_status ON lost_items (item_type, status);
CREATE INDEX IF NOT EXISTS idx_lost_items_occurred_date ON lost_items (occurred_date);
