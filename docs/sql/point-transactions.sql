-- 배포 전에 MariaDB에 한 번 적용합니다.
CREATE TABLE IF NOT EXISTS point_transactions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    description VARCHAR(255) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_point_transactions_user_created (user_id, created_at, id),
    CONSTRAINT chk_point_transactions_amount CHECK (amount <> 0),
    CONSTRAINT fk_point_transactions_user FOREIGN KEY (user_id)
        REFERENCES users (id) ON DELETE CASCADE
);
