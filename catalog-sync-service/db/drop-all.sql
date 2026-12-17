-- Drops every table of the service (local use only), so the schema files can be re-run.
--   mysql -u root -p catalog_sync < db/drop-all.sql
SET FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS notification, rejected_record, staging_record, product_price_history, product,
                     ingested_file, sync_run, reason_code, api_client, partner_contact, partner,
                     shedlock, INT_METADATA_STORE, flyway_schema_history;
SET FOREIGN_KEY_CHECKS = 1;
