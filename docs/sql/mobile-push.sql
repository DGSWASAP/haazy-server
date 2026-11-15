-- MariaDB. Apply after chat-sync.sql, errand-flow.sql and settings-info.sql, before JPA_DDL_AUTO=validate startup.
CREATE TABLE IF NOT EXISTS push_registry_lock (id BIGINT NOT NULL PRIMARY KEY);
INSERT IGNORE INTO push_registry_lock(id) VALUES (1);

ALTER TABLE notification_preferences ADD COLUMN IF NOT EXISTS chat_epoch BIGINT NOT NULL DEFAULT 0;
ALTER TABLE notification_preferences ADD COLUMN IF NOT EXISTS errand_epoch BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS push_devices (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 row_version BIGINT NOT NULL DEFAULT 0,
 installation_id VARCHAR(36) NOT NULL,
 user_id BIGINT NOT NULL,
 session_id BIGINT NOT NULL,
 platform VARCHAR(16) NOT NULL,
 fcm_token VARCHAR(4096) NULL,
 token_hash VARCHAR(64) NULL,
 binding_version BIGINT NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 chat_enabled BOOLEAN NOT NULL DEFAULT TRUE,
 errand_enabled BOOLEAN NOT NULL DEFAULT TRUE,
 chat_epoch BIGINT NOT NULL DEFAULT 0,
 errand_epoch BIGINT NOT NULL DEFAULT 0,
 updated_at DATETIME(6) NOT NULL,
 CONSTRAINT uk_push_installation UNIQUE(installation_id),
 CONSTRAINT uk_push_token_hash UNIQUE(token_hash),
 CONSTRAINT fk_push_device_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CONSTRAINT fk_push_device_session FOREIGN KEY(session_id) REFERENCES refresh_sessions(id) ON DELETE CASCADE,
 CONSTRAINT chk_push_platform CHECK(platform IN ('ANDROID','IOS')),
 CONSTRAINT chk_push_token_pair CHECK((fcm_token IS NULL AND token_hash IS NULL) OR (fcm_token IS NOT NULL AND token_hash IS NOT NULL)),
 INDEX idx_push_devices_owner(user_id,updated_at,id)
);
CREATE TABLE IF NOT EXISTS push_notifications (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 event_id VARCHAR(36) NOT NULL,
 event_key VARCHAR(160) NOT NULL,
 recipient_id BIGINT NOT NULL,
 actor_id BIGINT NULL,
 kind VARCHAR(40) NOT NULL,
 context_id BIGINT NOT NULL,
 reference_id BIGINT NULL,
 action_id BIGINT NULL,
 created_at DATETIME(6) NOT NULL,
 expires_at DATETIME(6) NOT NULL,
 CONSTRAINT uk_push_event_recipient UNIQUE(event_key,recipient_id),
 INDEX idx_push_notification_expiry(expires_at,id)
);
CREATE TABLE IF NOT EXISTS push_deliveries (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 notification_id BIGINT NOT NULL,
 device_id BIGINT NOT NULL,
 binding_version BIGINT NOT NULL,
 account_epoch BIGINT NOT NULL,
 device_epoch BIGINT NOT NULL,
 state VARCHAR(16) NOT NULL,
 attempts INT NOT NULL DEFAULT 0,
 next_attempt_at DATETIME(6) NOT NULL,
 claim_id VARCHAR(36) NULL,
 lease_until DATETIME(6) NULL,
 last_error VARCHAR(64) NULL,
 accepted_at DATETIME(6) NULL,
 CONSTRAINT uk_push_delivery_device UNIQUE(notification_id,device_id),
 CONSTRAINT fk_push_delivery_notification FOREIGN KEY(notification_id) REFERENCES push_notifications(id) ON DELETE CASCADE,
 CONSTRAINT chk_push_attempts CHECK(attempts >= 0),
 INDEX idx_push_delivery_due(state,next_attempt_at,id)
);
-- No device FK on deliveries: revoked credentials disappear immediately while the worker skips queued work.
-- This migration does not create tokens, enable FCM, replay historic business events, or modify any point data.
