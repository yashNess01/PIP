-- Local test users who log in with email + password (profiles local-fs and aws-dev only, like R__local_sample_data.sql).
-- Kept in its own file so adding it does not make Flyway re-run R__local_sample_data.sql (that would reset the
-- seeded partners' settings). Runs after it (Flyway orders repeatable files by name), so partner AMBIENT exists.
-- People who log in with email + password (local test users, BCrypt hashes). Passwords:
--   admin@local.test / Admin@12345 (ADMIN)          operator@local.test / Operator@12345 (OPERATOR)
--   ambient@local.test / Ambient@12345 (PARTNER AMBIENT)  new.user@local.test / Temp@12345 (must set a new password first)
-- A user that already exists is left as it is, so a password changed in the app is not reset by this file.
INSERT INTO app_user (email, name, password_hash, role, partner_id, must_change_password, created_by)
SELECT * FROM (
  SELECT 'admin@local.test' AS email, 'Local admin user' AS name,
         '$2a$10$XkZuqJpJOAXnc329xE/Uq.WF5htjPdpi8PdC4t/DtL8qbpnBrmE8W' AS password_hash, 'ADMIN' AS role,
         CAST(NULL AS UNSIGNED) AS partner_id, FALSE AS must_change_password, 'seed' AS created_by
  UNION ALL SELECT 'operator@local.test', 'Local operator user',
         '$2a$10$uXpltvlkxGNk0ukY8I2Hf.MYPuHlSTqJyIwVUWZbfppyxZEU0hOpC', 'OPERATOR',
         NULL, FALSE, 'seed'
  UNION ALL SELECT 'ambient@local.test', 'Ambient partner user',
         '$2a$10$uXNYrQlZUhZGVud/4a2hwecbay5Ni0SPzrWUAwCKc6qAKctOJ4al.', 'PARTNER',
         (SELECT id FROM partner WHERE code = 'AMBIENT'), FALSE, 'seed'
  UNION ALL SELECT 'new.user@local.test', 'New user (must change password)',
         '$2a$10$ppTYr5ZPQFb0Pz8.n0s6Gentl/e9ah.HqCzThfaFKHDDJfwpJT4Ra', 'OPERATOR',
         NULL, TRUE, 'seed'
) AS src
WHERE src.role <> 'PARTNER' OR src.partner_id IS NOT NULL   -- skip the partner user if AMBIENT is missing
ON DUPLICATE KEY UPDATE email = app_user.email;
