-- =====================================================================================
-- Allowed values of every "enum" column, in ONE place.
--
-- To rename a value (for example COMPLETED_WITH_REJECTS -> PARTIAL):
--   1. change it here (and UPDATE existing rows if any),
--   2. change dbValue in the matching Java enum (src/main/java/.../enums/*.java).
-- The Java constant name can stay the same; only the stored value moves.
--
-- Safe to run again: each CHECK is added only when a constraint of that name does not
-- exist yet (looked up in information_schema). MySQL 5.7 does not enforce CHECK
-- constraints, so on 5.7 they are skipped (the application validates the values anyway).
-- Each block builds one ALTER TABLE, or a no-op, and runs it as a prepared statement.
--
-- To drop a check entirely: ALTER TABLE <table> DROP CHECK <name>;
-- =====================================================================================

SET @checks_supported = (SELECT CAST(SUBSTRING_INDEX(VERSION(), '.', 1) AS UNSIGNED) >= 8);


-- partner
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_feed_type'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_feed_type CHECK (feed_type IN (''FULL'', ''DELTA''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_source_type'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_source_type CHECK (source_type IN (''API'', ''S3'', ''FOLDER'', ''UPLOAD''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_api_pagination'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_api_pagination CHECK (api_pagination IS NULL OR api_pagination IN (''PAGE'', ''CURSOR''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_api_auth_type'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_api_auth_type CHECK (api_auth_type IN (''NONE'', ''API_KEY'', ''BEARER''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_summary_mode'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_summary_mode CHECK (summary_mode IN (''EVERY_RUN'', ''REJECTS_ONLY'', ''OFF''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_thresholds'),
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_thresholds CHECK (reject_threshold_pct BETWEEN 0 AND 100 AND deactivation_guard_pct BETWEEN 0 AND 100)', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- api_client
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'api_client' AND CONSTRAINT_NAME = 'ck_api_client_role'),
  'ALTER TABLE api_client ADD CONSTRAINT ck_api_client_role CHECK (role IN (''ADMIN'', ''OPERATOR'', ''VIEWER'', ''PARTNER''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- reason_code
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'reason_code' AND CONSTRAINT_NAME = 'ck_reason_level'),
  'ALTER TABLE reason_code ADD CONSTRAINT ck_reason_level CHECK (rule_level IN (''FILE'', ''RECORD''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- sync_run
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'sync_run' AND CONSTRAINT_NAME = 'ck_run_mode'),
  'ALTER TABLE sync_run ADD CONSTRAINT ck_run_mode CHECK (run_mode IN (''LOAD'', ''VALIDATE_ONLY''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'sync_run' AND CONSTRAINT_NAME = 'ck_run_trigger'),
  'ALTER TABLE sync_run ADD CONSTRAINT ck_run_trigger CHECK (trigger_type IN (''SCHEDULED'', ''MANUAL'', ''UPLOAD'', ''FOLDER'', ''RETRY'', ''RESUBMIT''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'sync_run' AND CONSTRAINT_NAME = 'ck_run_source'),
  'ALTER TABLE sync_run ADD CONSTRAINT ck_run_source CHECK (source_type IN (''API'', ''S3'', ''FOLDER'', ''UPLOAD''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'sync_run' AND CONSTRAINT_NAME = 'ck_run_status'),
  'ALTER TABLE sync_run ADD CONSTRAINT ck_run_status CHECK (status IN (''IN_PROGRESS'', ''SUCCEEDED'', ''COMPLETED_WITH_REJECTS'', ''QUARANTINED'', ''DISCARDED'', ''REJECTED_FILE'', ''SKIPPED_DUPLICATE'', ''VALIDATED'', ''FAILED''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- product
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND CONSTRAINT_NAME = 'ck_product_status'),
  'ALTER TABLE product ADD CONSTRAINT ck_product_status CHECK (status IN (''ACTIVE'', ''INACTIVE'', ''DISCONTINUED''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND CONSTRAINT_NAME = 'ck_product_gtin'),
  'ALTER TABLE product ADD CONSTRAINT ck_product_gtin CHECK (gtin REGEXP ''^[0-9]{12}$'')', 'DO 0');   -- exactly 12 digits
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- staging_record
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'staging_record' AND CONSTRAINT_NAME = 'ck_staging_state'),
  'ALTER TABLE staging_record ADD CONSTRAINT ck_staging_state CHECK (state IN (''VALID'', ''CONFLICT''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- rejected_record
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'rejected_record' AND CONSTRAINT_NAME = 'ck_rej_resolution'),
  'ALTER TABLE rejected_record ADD CONSTRAINT ck_rej_resolution CHECK (resolution IN (''OPEN'', ''RESOLVED''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- notification
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'notification' AND CONSTRAINT_NAME = 'ck_notification_status'),
  'ALTER TABLE notification ADD CONSTRAINT ck_notification_status CHECK (status IN (''PENDING'', ''SENT'', ''FAILED''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(@checks_supported AND NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'notification' AND CONSTRAINT_NAME = 'ck_notification_event'),
  'ALTER TABLE notification ADD CONSTRAINT ck_notification_event CHECK (event_type IN (''RUN_FAILED'', ''RUN_QUARANTINED'', ''FILE_REJECTED'', ''RUN_SUMMARY''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
