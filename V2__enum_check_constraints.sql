-- =====================================================================================
-- Allowed values of every "enum" column, in ONE place.
--
-- To rename a value (for example COMPLETED_WITH_REJECTS -> PARTIAL):
--   1. change it here (and UPDATE existing rows if any),
--   2. change dbValue in the matching Java enum (src/main/java/.../domain/model/*.java).
-- The Java constant name can stay the same; only the stored value moves.
--
-- To drop a check entirely: ALTER TABLE <table> DROP CHECK <name>;
-- =====================================================================================

ALTER TABLE partner
  ADD CONSTRAINT ck_partner_feed_type      CHECK (feed_type IN ('FULL', 'DELTA')),
  ADD CONSTRAINT ck_partner_source_type    CHECK (source_type IN ('API', 'S3', 'FOLDER', 'UPLOAD')),
  ADD CONSTRAINT ck_partner_api_pagination CHECK (api_pagination IS NULL OR api_pagination IN ('PAGE', 'CURSOR')),
  ADD CONSTRAINT ck_partner_api_auth_type  CHECK (api_auth_type IN ('NONE', 'API_KEY', 'BEARER')),
  ADD CONSTRAINT ck_partner_summary_mode   CHECK (summary_mode IN ('EVERY_RUN', 'REJECTS_ONLY', 'OFF')),
  ADD CONSTRAINT ck_partner_thresholds     CHECK (reject_threshold_pct BETWEEN 0 AND 100
                                                  AND deactivation_guard_pct BETWEEN 0 AND 100);

ALTER TABLE api_client
  ADD CONSTRAINT ck_api_client_role CHECK (role IN ('ADMIN', 'OPERATOR', 'VIEWER', 'PARTNER'));

ALTER TABLE reason_code
  ADD CONSTRAINT ck_reason_level CHECK (rule_level IN ('FILE', 'RECORD'));

ALTER TABLE sync_run
  ADD CONSTRAINT ck_run_mode    CHECK (run_mode IN ('LOAD', 'VALIDATE_ONLY')),
  ADD CONSTRAINT ck_run_trigger CHECK (trigger_type IN ('SCHEDULED', 'MANUAL', 'UPLOAD', 'FOLDER', 'RETRY', 'RESUBMIT')),
  ADD CONSTRAINT ck_run_source  CHECK (source_type IN ('API', 'S3', 'FOLDER', 'UPLOAD')),
  ADD CONSTRAINT ck_run_status  CHECK (status IN ('RUNNING', 'SUCCEEDED', 'COMPLETED_WITH_REJECTS', 'QUARANTINED',
                                                  'DISCARDED', 'REJECTED_FILE', 'SKIPPED_DUPLICATE', 'VALIDATED', 'FAILED'));

ALTER TABLE product
  ADD CONSTRAINT ck_product_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'DISCONTINUED'));

ALTER TABLE staging_record
  ADD CONSTRAINT ck_staging_state CHECK (state IN ('VALID', 'CONFLICT'));

ALTER TABLE rejected_record
  ADD CONSTRAINT ck_rej_resolution CHECK (resolution IN ('OPEN', 'RESOLVED'));

ALTER TABLE notification_outbox
  ADD CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
  ADD CONSTRAINT ck_outbox_event  CHECK (event_type IN ('RUN_FAILED', 'RUN_QUARANTINED', 'FILE_REJECTED', 'RUN_SUMMARY'));
