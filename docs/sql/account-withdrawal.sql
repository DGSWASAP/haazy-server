-- MariaDB. Apply after withdrawal-point-receipts.sql before starting the new app.
ALTER TABLE users ADD COLUMN IF NOT EXISTS withdrawn_at DATETIME(6) NULL;
