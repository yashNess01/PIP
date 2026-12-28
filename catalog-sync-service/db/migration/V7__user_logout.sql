-- =====================================================================================
-- Logout for people who log in with email + password.
--   app_user.tokens_valid_after: tokens issued before this time are refused (set by POST /api/v1/auth/logout).
-- Safe to run again (adds the column only when it is missing; MySQL 5.7 and 8.x).
-- =====================================================================================
SET @ddl = IF(NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_user' AND COLUMN_NAME = 'tokens_valid_after'),
  'ALTER TABLE app_user ADD COLUMN tokens_valid_after DATETIME(3) NULL AFTER last_login_at', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
