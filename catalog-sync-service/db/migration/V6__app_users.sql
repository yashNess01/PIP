-- =====================================================================================
-- People who log in with email + password (a UI). Scripts and partner systems keep using API keys.
--   app_user              one row per person; the password is stored only as a BCrypt hash.
--   password_reset_token  "forgot password" links; only the SHA-256 of the token is stored, used once.
-- Safe to run again (IF NOT EXISTS). Works on MySQL 8.x; on 5.7 the CHECK constraints are ignored.
-- =====================================================================================

CREATE TABLE IF NOT EXISTS app_user (
  id                    BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  email                 VARCHAR(254)  NOT NULL,                 -- login name, stored lower case
  name                  VARCHAR(150)  NULL,
  password_hash         VARCHAR(100)  NOT NULL,                 -- BCrypt ($2a$10$...)
  role                  VARCHAR(20)   NOT NULL,                 -- ADMIN | OPERATOR | VIEWER | PARTNER
  partner_id            BIGINT        NULL,                     -- required when role = PARTNER
  enabled               BOOLEAN       NOT NULL DEFAULT TRUE,
  must_change_password  BOOLEAN       NOT NULL DEFAULT TRUE,    -- TRUE after an admin set a temporary password
  password_changed_at   DATETIME(3)   NULL,
  last_login_at         DATETIME(3)   NULL,
  created_at            DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_by            VARCHAR(100)  NULL,
  CONSTRAINT uk_app_user_email UNIQUE (email),
  CONSTRAINT fk_app_user_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT ck_app_user_role CHECK (role IN ('ADMIN', 'OPERATOR', 'VIEWER', 'PARTNER')),
  CONSTRAINT ck_app_user_partner CHECK ((role = 'PARTNER') = (partner_id IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS password_reset_token (
  id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT       NOT NULL,
  token_hash  CHAR(64)     NOT NULL,                            -- SHA-256 of the token in the email
  expires_at  DATETIME(3)  NOT NULL,
  used_at     DATETIME(3)  NULL,                                -- set when used, or when a newer link is sent
  created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_reset_token UNIQUE (token_hash),
  CONSTRAINT fk_reset_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
  INDEX ix_reset_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
