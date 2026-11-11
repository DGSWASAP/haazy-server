-- MariaDB. Apply after point-holds.sql, before starting the errand-flow version.
ALTER TABLE errands ADD COLUMN IF NOT EXISTS workflow_status VARCHAR(32) NOT NULL DEFAULT 'MATCHING';
ALTER TABLE errands ADD COLUMN IF NOT EXISTS current_action_id BIGINT NULL;
UPDATE errands SET workflow_status=status
WHERE workflow_status='MATCHING' AND status IN ('IN_PROGRESS','COMPLETED','CANCELLED');

CREATE TABLE IF NOT EXISTS errand_applications (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    errand_id BIGINT NOT NULL,
    applicant_id BIGINT NOT NULL,
    active_key VARCHAR(80) NULL,
    status VARCHAR(16) NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_errand_application_active UNIQUE (active_key),
    CONSTRAINT fk_errand_application_errand FOREIGN KEY (errand_id) REFERENCES errands(id) ON DELETE CASCADE,
    INDEX idx_errand_application_user (applicant_id,created_at,id),
    INDEX idx_errand_application_errand (errand_id,created_at,id)
);

CREATE TABLE IF NOT EXISTS errand_actions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    errand_id BIGINT NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    initiator_id BIGINT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    requested_at DATETIME(6) NOT NULL,
    deadline_at DATETIME(6) NULL,
    responded_by BIGINT NULL,
    response_decision VARCHAR(16) NULL,
    response_reason VARCHAR(1000) NULL,
    responded_at DATETIME(6) NULL,
    review_started_at DATETIME(6) NULL,
    review_cause VARCHAR(16) NULL,
    review_requested_by BIGINT NULL,
    review_reason VARCHAR(1000) NULL,
    resolution VARCHAR(16) NULL,
    resolution_reason VARCHAR(2000) NULL,
    resolved_by BIGINT NULL,
    resolved_at DATETIME(6) NULL,
    CONSTRAINT fk_errand_action_errand FOREIGN KEY (errand_id) REFERENCES errands(id) ON DELETE CASCADE,
    INDEX idx_errand_action_due (status,deadline_at,id),
    INDEX idx_errand_action_review (status,review_started_at,id)
);

CREATE TABLE IF NOT EXISTS errand_operation_keys (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    errand_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    operation_type VARCHAR(16) NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    result_id BIGINT NOT NULL,
    CONSTRAINT uk_errand_operation_key UNIQUE (errand_id,actor_id,operation_type,request_key),
    CONSTRAINT fk_errand_operation_errand FOREIGN KEY (errand_id) REFERENCES errands(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS errand_review_opinions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    action_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    content VARCHAR(2000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_errand_opinion_request UNIQUE (action_id,author_id,request_key),
    CONSTRAINT fk_errand_opinion_action FOREIGN KEY (action_id) REFERENCES errand_actions(id) ON DELETE CASCADE
);
-- This does not reserve money, select performers, invent past requests,
-- or settle existing errands. current_action_id is validated against the
-- errand ID by the service; no circular foreign key is introduced.
