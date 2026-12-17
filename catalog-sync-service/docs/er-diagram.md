# Catalog Sync Service: ER Diagram

[Technical specification](technical-specification.md) · [High-level architecture](high-level-architecture.md) · [Call flows](call-flow.md) · [ER diagram](er-diagram.md)

Version 1.4 · December 2026 · MySQL 8.4, InnoDB, utf8mb4, DATETIME(3) in UTC, Flyway migrations.

```mermaid
erDiagram
  PARTNER ||--o{ PRODUCT : offers
  PARTNER ||--o{ SYNC_RUN : has
  PARTNER ||--o{ PARTNER_CONTACT : notifies
  PARTNER ||--o{ INGESTED_FILE : sent
  PARTNER |o--o{ API_CLIENT : "scopes"
  PRODUCT ||--o{ PRODUCT_PRICE_HISTORY : changes
  SYNC_RUN ||--o{ PRODUCT_PRICE_HISTORY : caused
  SYNC_RUN ||--o{ STAGING_RECORD : stages
  SYNC_RUN ||--o{ REJECTED_RECORD : rejects
  SYNC_RUN ||--o| INGESTED_FILE : records
  SYNC_RUN ||--o{ NOTIFICATION : emits
  SYNC_RUN |o--o{ SYNC_RUN : "parent of"
  REASON_CODE ||--o{ REJECTED_RECORD : classifies
  REJECTED_RECORD |o--o{ REJECTED_RECORD : "previous of"
  PARTNER {
    bigint id PK
    varchar code UK
    varchar name
    enum feed_type "FULL or PARTIAL"
    enum source_type "S3 API FOLDER UPLOAD"
    decimal reject_threshold_pct
    decimal deactivation_guard_pct
    enum summary_mode "EVERY_RUN REJECTS_ONLY OFF"
    varchar api_secret_ref "secret name only"
    boolean enabled
  }
  PARTNER_CONTACT {
    bigint id PK
    bigint partner_id FK
    varchar name
    varchar email
    boolean notify_summary
    boolean notify_failures
  }
  PRODUCT {
    bigint id PK
    bigint partner_id FK
    char gtin "12 digits, UK with partner"
    varchar partner_sku "UK with partner"
    varchar name
    varchar brand
    varchar category
    decimal mrp
    decimal price "0 < price <= mrp"
    char currency "INR"
    decimal gst_rate
    varchar hsn_code
    date launch_date
    date discontinue_date "on or after launch_date"
    enum status "ACTIVE INACTIVE DISCONTINUED"
    char record_hash "SHA-256"
    bigint last_seen_run_id
    datetime deactivated_at
    int version
  }
  PRODUCT_PRICE_HISTORY {
    bigint id PK
    bigint product_id FK
    bigint run_id FK
    decimal old_mrp
    decimal new_mrp
    decimal old_price
    decimal new_price
    datetime changed_at
  }
  SYNC_RUN {
    bigint id PK
    char run_uuid UK
    bigint partner_id FK
    varchar run_mode "LOAD or VALIDATE_ONLY"
    varchar trigger_type "SCHEDULED MANUAL UPLOAD FOLDER RETRY RESUBMIT"
    varchar status
    varchar file_name
    char file_hash
    varchar raw_location
    int total_count
    int rejected_count
    int inserted_count
    int updated_count
    decimal reject_ratio
    bigint parent_run_id FK
    datetime started_at
    datetime heartbeat_at
    datetime finished_at
  }
  INGESTED_FILE {
    bigint id PK
    bigint partner_id FK
    char file_hash "UK with partner"
    bigint run_id FK
  }
  STAGING_RECORD {
    bigint run_id PK
    int row_number PK
    char gtin "UK with run"
    varchar partner_sku "UK with run"
    json payload
    char record_hash
    enum state "VALID or CONFLICT"
  }
  REJECTED_RECORD {
    bigint id PK
    char reject_ref UK
    bigint run_id FK
    bigint partner_id FK
    int row_number
    varchar gtin
    varchar primary_reason_code FK
    json reasons
    text raw_record
    enum resolution "OPEN or RESOLVED"
    bigint resolved_by_run_id FK
    bigint previous_reject_id FK
    datetime created_at
  }
  REASON_CODE {
    varchar code PK
    enum level "FILE or RECORD"
    varchar description
    varchar partner_action
  }
  NOTIFICATION {
    bigint id PK
    varchar event_type "RUN_FAILED RUN_SUMMARY ..."
    bigint run_id FK
    json payload
    enum status "PENDING SENT FAILED"
    int attempts
  }
  API_CLIENT {
    bigint id PK
    varchar client_id UK
    char key_hash "SHA-256"
    enum role "ADMIN OPERATOR VIEWER PARTNER"
    bigint partner_id FK
  }
```
<sub>Rendered image: [images/09-er.png](images/09-er.png)</sub>

## Tables

| Table | Purpose | Key constraints and indexes |
|---|---|---|
| partner | Partner configuration: source, feed type, thresholds, summary mode | UK code |
| partner_contact | Supplier contacts for run summaries and failure notices (v1.1) | UK (partner_id, email) |
| product | Current catalog, one row per partner offer | UK (partner_id, gtin), UK (partner_id, partner_sku); idx gtin; CHECK gtin = 12 digits; idx (status, deactivated_at) |
| product_price_history | MRP and price changes per run | idx (product_id, changed_at) |
| sync_run | Run history, including run mode (LOAD, VALIDATE_ONLY) and parent run for retries and resubmissions | UK run_uuid; idx (partner_id, started_at); idx (status, heartbeat_at) |
| ingested_file | Processed file hashes for duplicate detection | UK (partner_id, file_hash) |
| staging_record | Validated records waiting for promotion (7 days) | PK (run_id, row_number); UK (run_id, gtin); UK (run_id, partner_sku) |
| rejected_record | Rejected rows with reasons, original content, public reject_ref and resolution (v1.1) | UK reject_ref; idx (run_id, row_number); idx (partner_id, gtin); idx (resolution, run_id) |
| reason_code | Reason code catalogue, seeded by Flyway | PK code |
| notification | Pending and sent events (RUN_FAILED, RUN_QUARANTINED, RUN_SUMMARY, …) | idx (status, next_attempt_at) |
| api_client | Machine clients with SHA-256 hashed API keys, role and partner scope | UK client_id |
| shedlock, INT_METADATA_STORE | Distributed locks and accept-once file tracking | PK name / (METADATA_KEY, REGION) |

## Key rules the schema enforces

- `CHECK (price > 0 AND mrp > 0 AND price <= mrp)` on product: selling price can never exceed MRP.
- `CHECK (discontinue_date >= launch_date)` on product (when both are set), the database twin of R-DATE-ORDER.
- Upserts compare `record_hash`, so unchanged products are not rewritten; a price change writes one `product_price_history` row.
- Product rows reference runs by id without foreign keys, so purging old runs never blocks on products. Rejected records cascade with their run.
- Full DDL for product, sync_run, rejected_record and partner_contact is in section 14.1 of the [technical specification](technical-specification.md#141-core-ddl).
