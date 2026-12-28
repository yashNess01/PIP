-- Creates the database and runs every schema file in order, from the mysql client:
--   cd db && mysql -u root -p < install-all.sql
-- Safe to run again on a database that already has the tables and data: the database is
-- created only if it does not exist, tables only if they do not exist, CHECK constraints
-- only if missing, and seed rows are upserts. Works on MySQL 8.x and 5.7.
-- If the application later starts against this database, Flyway baselines it (version 0)
-- and runs the same files again, which changes nothing.
CREATE DATABASE IF NOT EXISTS catalog_sync CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE catalog_sync;
SOURCE migration/V1__create_schema.sql;
SOURCE migration/V2__enum_check_constraints.sql;
SOURCE migration/V3__seed_reason_codes.sql;
SOURCE migration/V4__rename_feed_type_delta_to_partial.sql;
SOURCE migration/V5__upload_confirmation.sql;
SOURCE migration/V6__app_users.sql;
SOURCE migration/V7__user_logout.sql;
SOURCE seed/R__local_sample_data.sql;
SOURCE seed/R__local_users.sql;
