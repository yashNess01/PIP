-- =====================================================================================
-- LOCAL / DEMO DATA ONLY. Applied by Flyway only in the local profiles
-- (spring.flyway.locations includes classpath:db/seed). Never used on AWS.
-- Safe to run again: every insert is an upsert (existing rows are updated, not duplicated).
-- Written without the MySQL 8 row alias (VALUES ... AS new), so it also runs on MySQL 5.7.
--
-- API keys below (send as header X-API-Key):
--   local-admin-key     -> ADMIN
--   local-operator-key  -> OPERATOR
--   local-viewer-key    -> VIEWER
--   local-ambient-key   -> PARTNER scoped to AMBIENT
-- Only their SHA-256 hashes are stored.
-- =====================================================================================

INSERT INTO partner (code, name, feed_type, source_type, api_base_url, api_pagination,
                     api_page_size, api_auth_type, api_secret_ref, reject_threshold_pct, deactivation_guard_pct,
                     summary_mode, enabled)
SELECT * FROM (
  SELECT 'AMBIENT' AS code, 'Ambient Electronics' AS name, 'FULL' AS feed_type, 'UPLOAD' AS source_type,
         CAST(NULL AS CHAR(500)) AS api_base_url, CAST(NULL AS CHAR(20)) AS api_pagination,
         500 AS api_page_size, 'NONE' AS api_auth_type, CAST(NULL AS CHAR(200)) AS api_secret_ref,
         25.00 AS reject_threshold_pct, 20.00 AS deactivation_guard_pct, 'EVERY_RUN' AS summary_mode, TRUE AS enabled
  UNION ALL
  SELECT 'STABILO', 'Stabilo Stationery', 'PARTIAL', 'S3', NULL, NULL, 500, 'NONE', NULL, 25.00, 20.00, 'REJECTS_ONLY', TRUE
  UNION ALL
  SELECT 'FRESHMART', 'FreshMart Grocery', 'PARTIAL', 'API',
         'http://localhost:8080/stub/partners/FRESHMART', 'PAGE', 500, 'API_KEY', 'catalog-sync/partners/FRESHMART', 25.00, 20.00, 'EVERY_RUN', TRUE
  UNION ALL
  SELECT 'PAPERCO', 'PaperCo Supplies', 'PARTIAL', 'FOLDER',
         NULL, NULL, 500, 'NONE', NULL, 25.00, 20.00, 'EVERY_RUN', TRUE
) AS src
ON DUPLICATE KEY UPDATE name = src.name, feed_type = src.feed_type, source_type = src.source_type,
                        api_base_url = src.api_base_url,
                        api_pagination = src.api_pagination, api_auth_type = src.api_auth_type,
                        api_secret_ref = src.api_secret_ref, summary_mode = src.summary_mode;

INSERT INTO partner_contact (partner_id, name, email, notify_summary, notify_failures)
SELECT src.partner_id, src.name, src.email, TRUE, TRUE
FROM (SELECT p.id AS partner_id, c.name, c.email
      FROM partner p
      JOIN (SELECT 'AMBIENT' AS code, 'Ambient Catalog Team' AS name, 'catalog@ambient.example' AS email
            UNION ALL SELECT 'STABILO', 'Stabilo Data', 'data@stabilo.example'
            UNION ALL SELECT 'FRESHMART', 'FreshMart IT', 'it@freshmart.example'
            UNION ALL SELECT 'PAPERCO', 'PaperCo Ops', 'ops@paperco.example') c ON c.code = p.code) AS src
ON DUPLICATE KEY UPDATE name = src.name;

INSERT INTO api_client (client_id, name, key_hash, role, partner_id, created_by)
SELECT * FROM (
  SELECT 'local-admin' AS client_id, 'Local admin' AS name,
         '4ab7b7cd7a009307f975da639ffcb2f104e371d271e936dab005ee993474b81d' AS key_hash, 'ADMIN' AS role,
         CAST(NULL AS UNSIGNED) AS partner_id, 'seed' AS created_by
  UNION ALL SELECT 'local-operator', 'Local operator',
         'a4462a45549d16087618a1c6bb479e579cddf2d4aa089c8f98b0b88d5f52d428', 'OPERATOR', NULL, 'seed'
  UNION ALL SELECT 'local-viewer', 'Local viewer',
         'e30273f7d6af4b85e28b85b57e70b499a03025fe1dbe5b3261ad57147a33600f', 'VIEWER', NULL, 'seed'
  UNION ALL SELECT 'ambient-feed', 'Ambient partner system',
         'd45b21b7c3c518d82cbe8a3aa30efacc5b764a75cdf07535691a10a3b9ee9c10', 'PARTNER',
         (SELECT id FROM partner WHERE code = 'AMBIENT'), 'seed'
) AS src
ON DUPLICATE KEY UPDATE name = src.name, role = src.role, partner_id = src.partner_id;
