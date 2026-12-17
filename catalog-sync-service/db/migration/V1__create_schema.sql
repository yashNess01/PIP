-- =====================================================================================
-- Catalog Sync Service : schema (MySQL 8.4, also runs on 5.7; InnoDB, utf8mb4, times stored in UTC)
--
-- Plain SQL. You can run this file directly:
--     mysql -u root -p catalog_sync < db/migration/V1__create_schema.sql
-- or let the application run it through Flyway on start-up (same file).
--
-- Safe to run again: every table is CREATE TABLE IF NOT EXISTS, so a table that already
-- exists is left as it is (with its data). Indexes and keys are declared inside each
-- CREATE TABLE, so they are skipped together with the table.
--
-- Naming notes (change freely, then update the matching Java entity / *Sql class):
--   * "Enum" columns are VARCHAR, not MySQL ENUM, so a value can be renamed without an
--     ALTER of the column type. Their allowed values are kept in ONE place:
--     V2__enum_check_constraints.sql. The Java side maps them in domain/model enums.
--   * The spec called the row column "row_number"; ROW_NUMBER is a reserved word in
--     MySQL 8, so it is named row_num here.
-- =====================================================================================

-- -------------------------------------------------------------------------------------
-- partner : one row per supplier / data source
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS partner (
  id                      BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  code                    VARCHAR(40)   NOT NULL,               -- public code, e.g. AMBIENT
  name                    VARCHAR(150)  NOT NULL,
  feed_type               VARCHAR(20)   NOT NULL DEFAULT 'DELTA',     -- FULL | DELTA
  source_type             VARCHAR(20)   NOT NULL DEFAULT 'UPLOAD',    -- API | S3 | FOLDER | UPLOAD
  api_base_url            VARCHAR(500)  NULL,
  api_pagination          VARCHAR(20)   NULL,                   -- PAGE | CURSOR
  api_page_size           INT           NOT NULL DEFAULT 500,
  api_auth_type           VARCHAR(20)   NOT NULL DEFAULT 'NONE',      -- NONE | API_KEY | BEARER
  api_secret_ref          VARCHAR(200)  NULL,                   -- name of the secret, never the value
  reject_threshold_pct    DECIMAL(5,2)  NOT NULL DEFAULT 25.00,
  deactivation_guard_pct  DECIMAL(5,2)  NOT NULL DEFAULT 20.00,
  summary_mode            VARCHAR(20)   NOT NULL DEFAULT 'EVERY_RUN', -- EVERY_RUN | REJECTS_ONLY | OFF
  enabled                 BOOLEAN       NOT NULL DEFAULT TRUE,
  version                 INT           NOT NULL DEFAULT 0,
  created_at              DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at              DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  updated_by              VARCHAR(100)  NULL,
  CONSTRAINT uk_partner_code UNIQUE (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- partner_contact : who receives run summaries and failure notices
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS partner_contact (
  id               BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  partner_id       BIGINT        NOT NULL,
  name             VARCHAR(100)  NOT NULL,
  email            VARCHAR(255)  NOT NULL,
  notify_summary   BOOLEAN       NOT NULL DEFAULT TRUE,
  notify_failures  BOOLEAN       NOT NULL DEFAULT TRUE,
  created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_contact_partner_email UNIQUE (partner_id, email),
  CONSTRAINT fk_contact_partner FOREIGN KEY (partner_id) REFERENCES partner (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- api_client : machine clients. Keys are stored only as SHA-256 hashes (hex).
-- Two key slots so a key can be rotated without downtime: after a rotation the previous key
-- (secondary_key_hash) keeps working until secondary_key_expires_at (rotation grace, default
-- 7 days, catalog-sync.retention.rotated-key-grace), then it is refused and cleared.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS api_client (
  id                  BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  client_id           VARCHAR(100)  NOT NULL,
  name                VARCHAR(150)  NOT NULL,
  key_hash            CHAR(64)      NOT NULL,
  secondary_key_hash  CHAR(64)      NULL,                     -- previous key after a rotation
  secondary_key_expires_at DATETIME(3) NULL,                 -- the previous key stops working at this time
  role                VARCHAR(20)   NOT NULL,                 -- ADMIN | OPERATOR | VIEWER | PARTNER
  partner_id          BIGINT        NULL,                     -- required when role = PARTNER
  enabled             BOOLEAN       NOT NULL DEFAULT TRUE,
  expires_at          DATETIME(3)   NULL,
  last_used_at        DATETIME(3)   NULL,
  created_at          DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_by          VARCHAR(100)  NULL,
  revoked_at          DATETIME(3)   NULL,
  CONSTRAINT uk_api_client_id UNIQUE (client_id),
  CONSTRAINT uk_api_client_key UNIQUE (key_hash),
  CONSTRAINT fk_api_client_partner FOREIGN KEY (partner_id) REFERENCES partner (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Databases created before the column existed get it here (safe to run again; MySQL 5.7 and 8.4).
SET @ddl = IF(NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'api_client' AND COLUMN_NAME = 'secondary_key_expires_at'),
  'ALTER TABLE api_client ADD COLUMN secondary_key_expires_at DATETIME(3) NULL AFTER secondary_key_hash', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------------------------------------------------------------------------
-- reason_code : catalogue of file and record rules (seeded by V3)
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS reason_code (
  code            VARCHAR(40)   NOT NULL PRIMARY KEY,         -- e.g. R-GTIN-CHECKDIGIT
  rule_level      VARCHAR(10)   NOT NULL,                     -- FILE | RECORD
  field_name      VARCHAR(60)   NULL,
  description     VARCHAR(500)  NOT NULL,
  partner_action  VARCHAR(500)  NOT NULL,
  run_outcome     VARCHAR(30)   NULL                          -- for file rules: the run status it causes
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- sync_run : one row per execution, whatever started it. Kept 12 months.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sync_run (
  id                 BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,
  run_uuid           CHAR(36)       NOT NULL,                 -- public id
  partner_id         BIGINT         NOT NULL,
  run_mode           VARCHAR(20)    NOT NULL DEFAULT 'LOAD',  -- LOAD | VALIDATE_ONLY
  trigger_type       VARCHAR(20)    NOT NULL,                 -- SCHEDULED | MANUAL | UPLOAD | FOLDER | RETRY | RESUBMIT
  source_type        VARCHAR(20)    NOT NULL,                 -- API | S3 | FOLDER | UPLOAD
  triggered_by       VARCHAR(100)   NOT NULL,
  status             VARCHAR(30)    NOT NULL,                 -- see V2 for the list
  file_name          VARCHAR(255)   NULL,
  file_size          BIGINT         NULL,
  file_hash          CHAR(64)       NULL,
  raw_location       VARCHAR(500)   NULL,
  idempotency_key    VARCHAR(100)   NULL,
  total_count        INT            NOT NULL DEFAULT 0,
  valid_count        INT            NOT NULL DEFAULT 0,
  rejected_count     INT            NOT NULL DEFAULT 0,
  inserted_count     INT            NOT NULL DEFAULT 0,
  updated_count      INT            NOT NULL DEFAULT 0,
  unchanged_count    INT            NOT NULL DEFAULT 0,
  deactivated_count  INT            NOT NULL DEFAULT 0,
  reject_ratio       DECIMAL(5,2)   NULL,                     -- percent
  error_code         VARCHAR(40)    NULL,
  error_message      VARCHAR(1000)  NULL,
  attempt            INT            NOT NULL DEFAULT 1,
  parent_run_id      BIGINT         NULL,                     -- retry / resubmit parent
  decided_by         VARCHAR(100)   NULL,                     -- who approved / discarded a quarantined run
  decided_at         DATETIME(3)    NULL,
  instance_id        VARCHAR(100)   NOT NULL,
  started_at         DATETIME(3)    NOT NULL,
  heartbeat_at       DATETIME(3)    NOT NULL,
  finished_at        DATETIME(3)    NULL,
  CONSTRAINT uk_run_uuid UNIQUE (run_uuid),
  CONSTRAINT uk_run_idempotency UNIQUE (partner_id, idempotency_key),
  CONSTRAINT fk_run_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT fk_run_parent FOREIGN KEY (parent_run_id) REFERENCES sync_run (id) ON DELETE SET NULL,
  INDEX idx_run_partner_started (partner_id, started_at),
  INDEX idx_run_status_heartbeat (status, heartbeat_at),
  INDEX idx_run_started (started_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- ingested_file : file hashes already processed (duplicate-file detection)
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ingested_file (
  id          BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  partner_id  BIGINT        NOT NULL,
  file_hash   CHAR(64)      NOT NULL,
  file_name   VARCHAR(255)  NULL,
  run_id      BIGINT        NOT NULL,
  created_at  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_ingested_partner_hash UNIQUE (partner_id, file_hash),
  CONSTRAINT fk_ingested_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT fk_ingested_run FOREIGN KEY (run_id) REFERENCES sync_run (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- product : current catalog, one row per partner offer (a GTIN is unique within a partner)
-- Run ids are kept without foreign keys so purging old runs never blocks on products.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS product (
  id                   BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,
  public_id            CHAR(36)       NOT NULL,               -- id used by the API (database ids are never exposed)
  partner_id           BIGINT         NOT NULL,
  gtin                 CHAR(12)       NOT NULL,               -- exactly 12 digits (0-9), unique per partner
  partner_sku          VARCHAR(64)    NOT NULL,
  name                 VARCHAR(255)   NOT NULL,
  brand                VARCHAR(100)   NOT NULL,
  category             VARCHAR(100)   NOT NULL,
  description          TEXT           NULL,
  mrp                  DECIMAL(12,2)  NOT NULL,
  price                DECIMAL(12,2)  NOT NULL,
  currency             CHAR(3)        NOT NULL DEFAULT 'INR',
  gst_rate             DECIMAL(5,2)   NULL,
  hsn_code             VARCHAR(8)     NULL,
  unit_of_measure      VARCHAR(10)    NULL,
  net_quantity         DECIMAL(12,3)  NULL,
  image_url            VARCHAR(1000)  NULL,
  launch_date          DATE           NULL,                   -- partner launch date (R-DATE-* rules)
  discontinue_date     DATE           NULL,                   -- planned end of sale; >= launch_date
  status               VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | INACTIVE | DISCONTINUED
  inactive_reason      VARCHAR(40)    NULL,                   -- NOT_IN_FEED | DISCONTINUED_BY_PARTNER
  record_hash          CHAR(64)       NOT NULL,               -- SHA-256 of the canonical fields
  first_seen_run_id    BIGINT         NOT NULL,
  last_seen_run_id     BIGINT         NOT NULL,
  last_changed_run_id  BIGINT         NOT NULL,
  deactivated_at       DATETIME(3)    NULL,
  version              INT            NOT NULL DEFAULT 0,
  created_at           DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at           DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_product_public_id UNIQUE (public_id),
  CONSTRAINT uk_product_partner_gtin UNIQUE (partner_id, gtin),
  CONSTRAINT uk_product_partner_sku UNIQUE (partner_id, partner_sku),
  CONSTRAINT fk_product_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT ck_product_price CHECK (price > 0 AND mrp > 0 AND price <= mrp),
  CONSTRAINT ck_product_dates CHECK (discontinue_date IS NULL OR launch_date IS NULL OR discontinue_date >= launch_date),
  INDEX idx_product_gtin (gtin),
  INDEX idx_product_status (status, deactivated_at),
  INDEX idx_product_brand (brand),
  INDEX idx_product_category (category),
  INDEX idx_product_partner_seen (partner_id, status, last_seen_run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- product_price_history : every MRP / price change, with the run that caused it
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS product_price_history (
  id          BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,
  product_id  BIGINT         NOT NULL,
  run_id      BIGINT         NOT NULL,
  old_mrp     DECIMAL(12,2)  NULL,
  new_mrp     DECIMAL(12,2)  NOT NULL,
  old_price   DECIMAL(12,2)  NULL,
  new_price   DECIMAL(12,2)  NOT NULL,
  changed_at  DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_price_product FOREIGN KEY (product_id) REFERENCES product (id) ON DELETE CASCADE,
  INDEX idx_price_product_changed (product_id, changed_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- staging_record : validated rows of a run, waiting for promotion (kept 7 days)
-- The unique keys detect duplicate GTINs / SKUs inside one input without holding it in memory.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS staging_record (
  run_id       BIGINT        NOT NULL,
  row_num      INT           NOT NULL,                        -- spreadsheet row number (header = 1)
  gtin         CHAR(12)      NOT NULL,                        -- exactly 12 digits (0-9)
  partner_sku  VARCHAR(64)   NOT NULL,
  payload      JSON          NOT NULL,                        -- the canonical product
  record_hash  CHAR(64)      NOT NULL,
  raw_record   TEXT          NOT NULL,
  reject_ref   CHAR(36)      NULL,                            -- set on resubmitted rows
  state        VARCHAR(20)   NOT NULL DEFAULT 'VALID',        -- VALID | CONFLICT
  created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (run_id, row_num),
  CONSTRAINT uk_staging_run_gtin UNIQUE (run_id, gtin),
  CONSTRAINT uk_staging_run_sku UNIQUE (run_id, partner_sku),
  CONSTRAINT fk_staging_run FOREIGN KEY (run_id) REFERENCES sync_run (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- rejected_record : every rejected row with its reasons and original text (kept 90 days)
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rejected_record (
  id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  reject_ref           CHAR(36)      NOT NULL,                -- public row reference, used to resubmit
  run_id               BIGINT        NOT NULL,
  partner_id           BIGINT        NOT NULL,
  row_num              INT           NOT NULL,
  gtin                 VARCHAR(20)   NULL,
  partner_sku          VARCHAR(64)   NULL,
  primary_reason_code  VARCHAR(40)   NOT NULL,
  reasons              JSON          NOT NULL,                -- [{code, field, message, value}]
  raw_record           TEXT          NOT NULL,
  resolution           VARCHAR(20)   NOT NULL DEFAULT 'OPEN', -- OPEN | RESOLVED
  resolved_by_run_id   BIGINT        NULL,
  resolved_at          DATETIME(3)   NULL,
  previous_reject_id   BIGINT        NULL,
  created_at           DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_rej_ref UNIQUE (reject_ref),
  CONSTRAINT fk_rej_run FOREIGN KEY (run_id) REFERENCES sync_run (id) ON DELETE CASCADE,
  CONSTRAINT fk_rej_reason FOREIGN KEY (primary_reason_code) REFERENCES reason_code (code),
  CONSTRAINT fk_rej_previous FOREIGN KEY (previous_reject_id) REFERENCES rejected_record (id) ON DELETE SET NULL,
  INDEX idx_rej_run (run_id, row_num),
  INDEX idx_rej_partner_gtin (partner_id, gtin),
  INDEX idx_rej_partner_sku (partner_id, partner_sku),
  INDEX idx_rej_resolution (resolution, run_id),
  INDEX idx_rej_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- notification : alert / summary events written in the run's final transaction
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS notification (
  id               BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_type       VARCHAR(40)    NOT NULL,                   -- RUN_FAILED | RUN_QUARANTINED | FILE_REJECTED | RUN_SUMMARY
  run_id           BIGINT         NULL,
  payload          JSON           NOT NULL,
  status           VARCHAR(20)    NOT NULL DEFAULT 'PENDING', -- PENDING | SENT | FAILED
  attempts         INT            NOT NULL DEFAULT 0,
  next_attempt_at  DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  last_error       VARCHAR(1000)  NULL,
  created_at       DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  sent_at          DATETIME(3)    NULL,
  CONSTRAINT fk_notification_run FOREIGN KEY (run_id) REFERENCES sync_run (id) ON DELETE SET NULL,
  INDEX idx_notification_status_next (status, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- -------------------------------------------------------------------------------------
-- shedlock : distributed locks (one per partner: catalog-sync:{partnerCode}, plus jobs)
-- Standard ShedLock table.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shedlock (
  name        VARCHAR(64)   NOT NULL PRIMARY KEY,
  lock_until  TIMESTAMP(3)  NOT NULL,
  locked_at   TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  locked_by   VARCHAR(255)  NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- -------------------------------------------------------------------------------------
-- INT_METADATA_STORE : Spring Integration accept-once store for S3 / folder files
-- Standard Spring Integration table.
-- -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS INT_METADATA_STORE (
  METADATA_KEY    VARCHAR(255)   NOT NULL,
  METADATA_VALUE  VARCHAR(4000)  NOT NULL,
  REGION          VARCHAR(100)   NOT NULL,
  CONSTRAINT INT_METADATA_STORE_PK PRIMARY KEY (METADATA_KEY, REGION)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
