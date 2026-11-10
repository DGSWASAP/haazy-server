-- Prerequisite: point-transactions.sql and point-holds.sql.
-- A receipt is retained even when the confirmed balance is zero.
CREATE TABLE IF NOT EXISTS withdrawal_point_receipts (
    user_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT chk_withdrawal_receipt_amount CHECK (amount >= 0),
    CONSTRAINT fk_withdrawal_receipt_user FOREIGN KEY (user_id)
        REFERENCES users (id) ON DELETE RESTRICT
);
