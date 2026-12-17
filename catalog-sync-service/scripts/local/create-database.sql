-- =====================================================================================
-- One-time setup for running locally, on a MySQL installed on the laptop.
--   pip              the application database (already created manually; Flyway creates
--                     the tables at startup). The app connects to it as root/root, the
--                     application.yml defaults, so no dedicated user is created for it here.
--   catalog_sync_it  an empty database for the end-to-end tests (cleaned on every test run),
--                     kept separate from pip so the test can freely wipe it.
-- Run as root (MySQL Workbench, or: mysql -u root -p < scripts/local/create-database.sql)
-- =====================================================================================
CREATE DATABASE IF NOT EXISTS catalog_sync_it CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'catalog'@'localhost' IDENTIFIED BY 'catalog';
CREATE USER IF NOT EXISTS 'catalog'@'127.0.0.1' IDENTIFIED BY 'catalog';

GRANT ALL PRIVILEGES ON catalog_sync_it.* TO 'catalog'@'localhost', 'catalog'@'127.0.0.1';
FLUSH PRIVILEGES;
