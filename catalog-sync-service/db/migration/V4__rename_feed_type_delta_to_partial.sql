-- =====================================================================================
-- Renames the stored feed type DELTA to PARTIAL (partner.feed_type). The meaning is the same:
-- the partner sends only new or changed products, and nothing is deactivated for being absent.
--
-- V1 and V2 still say DELTA on purpose: Flyway refuses to start when an applied file changes.
-- Safe to run again, like the other files. On MySQL 5.7 there is no CHECK to replace.
-- =====================================================================================

-- 1. Drop the old CHECK (FULL, DELTA) so that the rows can be updated.
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'partner' AND CONSTRAINT_NAME = 'ck_partner_feed_type'),
  'ALTER TABLE partner DROP CHECK ck_partner_feed_type', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. Move existing partners, and the column default, to the new value.
UPDATE partner SET feed_type = 'PARTIAL' WHERE feed_type = 'DELTA';
ALTER TABLE partner ALTER COLUMN feed_type SET DEFAULT 'PARTIAL';

-- 3. Add the new CHECK (FULL, PARTIAL).
SET @checks_supported = (SELECT CAST(SUBSTRING_INDEX(VERSION(), '.', 1) AS UNSIGNED) >= 8);
SET @ddl = IF(@checks_supported,
  'ALTER TABLE partner ADD CONSTRAINT ck_partner_feed_type CHECK (feed_type IN (''FULL'', ''PARTIAL''))', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
