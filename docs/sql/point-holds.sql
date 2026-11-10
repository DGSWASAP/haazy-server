-- MariaDB. Apply after point-transactions.sql and before starting this version.
-- No existing points, errands, or recipients are funded automatically.
ALTER TABLE point_transactions ADD COLUMN IF NOT EXISTS reference_key VARCHAR(100) NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_point_transaction_reference ON point_transactions (reference_key);

CREATE TABLE IF NOT EXISTS errand_point_holds (
    id BIGINT NOT NULL AUTO_INCREMENT,
    errand_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    performer_id BIGINT NULL,
    amount BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_point_hold_errand UNIQUE (errand_id),
    CONSTRAINT chk_point_hold_amount CHECK (amount >= 0),
    CONSTRAINT chk_point_hold_state CHECK (state IN ('RESERVED','SETTLED','RELEASED')),
    INDEX idx_point_hold_requester_state (requester_id, state),
    INDEX idx_point_hold_performer_state (performer_id, state)
);
-- Numeric account/errand IDs are audit references, so deleting an unstarted
-- post cannot cascade away its released funding record. Active participants
-- cannot be removed through the administrator API.
