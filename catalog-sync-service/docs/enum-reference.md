# Enum reference

Every enum lives in `com.company.catalogsync.enums`. An enum that is saved in the database implements `DbEnum`, so its Java constant and its stored value are declared separately (`IN_PROGRESS("IN_PROGRESS")`). Each stored enum column is a `VARCHAR` with a `CHECK` constraint in `db/migration/V2__enum_check_constraints.sql`. To rename a stored value, change `dbValue()` in the enum and add a new migration that updates the rows and the CHECK constraint (example: `V4__rename_feed_type_delta_to_partial.sql`). Do not edit a migration that has already run.

## Run lifecycle

### RunStatus (`sync_run.status`, CHECK `ck_run_status`)
The state of one run. Every move between states is checked by `canMoveTo`/`moveTo`, and a wrong move throws `IllegalRunTransitionException`.

| Value | Meaning | Can move to |
|---|---|---|
| IN_PROGRESS | The run row has been created, the partner lock is held and the input is being processed. The heartbeat is updated on every chunk. (Renamed from RUNNING in v1.5.) | any outcome below except DISCARDED |
| SUCCEEDED | Promoted with 0 rejects | final |
| COMPLETED_WITH_REJECTS | Promoted. Some rows were rejected, at or under the threshold. | final |
| QUARANTINED | The reject ratio or the deactivation guard was exceeded. Nothing has been loaded yet. | SUCCEEDED, COMPLETED_WITH_REJECTS (an ADMIN approves, or the uploader confirms an F-DEACT-CONFIRM upload), DISCARDED |
| DISCARDED | An ADMIN discarded a quarantined run. Nothing was loaded. | final |
| REJECTED_FILE | A file-level rule failed (header, encoding, size and so on). Nothing was loaded. | final |
| SKIPPED_DUPLICATE | A file with the same SHA-256 was already processed for this partner. | final |
| VALIDATED | A dry run finished. Its report goes to the caller. | final |
| FAILED | A technical error after retries, or the run was abandoned (stale heartbeat). A retry creates a new run. | final |

Helpers:
- `isFinal()`: every status except IN_PROGRESS and QUARANTINED.
- `isLoaded()`: SUCCEEDED or COMPLETED_WITH_REJECTS.
- `recordsFileHash()`: the loaded statuses plus QUARANTINED. These remember the file hash for duplicate detection.

### RunMode (`sync_run.run_mode`)
- **LOAD:** writes products.
- **VALIDATE_ONLY:** a dry run (`?mode=validate`). It takes no lock, writes no products and sends no email. It ends as VALIDATED.

### TriggerType (`sync_run.trigger_type`)
What started the run:
- **SCHEDULED:** the 2 AM nightly cron.
- **MANUAL:** an operator called the trigger endpoint.
- **UPLOAD:** REST file upload.
- **FOLDER:** shared-folder polling.
- **RETRY:** the retry endpoint or the automatic retry of a failed run.
- **RESUBMIT:** upload of fixed rejects (`?resubmitOf=`).

### SourceType (`partner.source_type`, `sync_run.source_type`)
Where the data comes from: **API** (the partner REST API), **S3** (the inbound bucket), **FOLDER** (the shared folder) or **UPLOAD** (REST upload).

### UploadMode (request only, not stored)
The upload endpoint's mode: **LOAD**, **VALIDATE** (dry run, maps to RunMode VALIDATE_ONLY) or **RESUBMIT** (when `resubmitOf` is given).

### InputFormat (not stored)
The physical format of the archived input, worked out from the file extension: **CSV** (`.csv`) for files, **NDJSON** (`.ndjson`) for partner API pulls.

## Partner configuration

### FeedType (`partner.feed_type`)
- **FULL:** the partner sends its whole catalog every time. Active products missing from a successful run become INACTIVE (NOT_IN_FEED), and the deactivation guard (20%) applies.
- **PARTIAL:** the partner sends only new or changed products (stored as DELTA before V4). Nothing is deactivated for being absent; the partner must send DISCONTINUED rows.

### ApiPagination (`partner.api_pagination`)
How a partner REST API is paged: **PAGE** (page and size) or **CURSOR** (next-cursor token).

### ApiAuthType (`partner.api_auth_type`)
How we authenticate to the partner API:
- **NONE:** no authentication.
- **API_KEY:** a key header.
- **BEARER:** a bearer token.

The secret value comes from `SecretsProvider` using `api_secret_ref`.

### SummaryMode (`partner.summary_mode`)
When the partner gets the run summary email:
- **EVERY_RUN:** the default.
- **REJECTS_ONLY:** skipped for a clean, fully successful run.
- **OFF:** no summaries.

## Data

### ProductStatus (`product.status`)
- **ACTIVE**
- **INACTIVE:** missing from a FULL feed. The product comes back as ACTIVE if it reappears.
- **DISCONTINUED:** the partner sent `status = DISCONTINUED`.

Only ACTIVE and DISCONTINUED are accepted in a file (rule R-STATUS).

### StagingState (`staging_record.state`)
- **VALID:** the row is waiting for promotion.
- **CONFLICT:** another row in the same run has the same GTIN or SKU. These rows are rejected instead of promoted.

### Resolution (`rejected_record.resolution`)
- **OPEN:** the row is still wrong.
- **RESOLVED:** a later RESUBMIT run loaded the fixed row. `resolved_by_run_id` and `resolved_at` record which run and when.

### CanonicalField (not stored, defines the file template)
The canonical columns in header order. Each one has a `header`, a `required` flag, a `format` text and an `example`, which feed the template and rules download.

Columns:
- **Required:** gtin, partner_sku, product_name, brand, category, mrp, price.
- **Optional:** description, currency, gst_rate, hsn_code, unit_of_measure, net_quantity, image_url, status, launch_date, discontinue_date.
- **Resubmit only:** reject_ref.

## Validation

### ReasonCode (`reason_code.code`, seeded in V3 and V5)
Stable codes for every rule. The Java constant uses underscores (`R_GTIN_CHECKDIGIT`) and the stored code uses hyphens (`R-GTIN-CHECKDIGIT`). The description and the partner action (how to fix) are in the `reason_code` table. A test checks that the enum and the migrations match.
- **File level (F-…):**
  - EMPTY, TYPE, SIZE, ROWS, ENCODING, HEADER, PARTNER and RESUBMIT-PARENT make the run REJECTED_FILE.
  - DUPLICATE makes it SKIPPED_DUPLICATE.
  - DEACT-GUARD (an admin decides) and DEACT-CONFIRM (the uploader decides) make it QUARANTINED.
  - THRESHOLD makes an upload REJECTED_FILE and an automatic feed QUARANTINED.
  - SOURCE-UNAVAILABLE makes it FAILED.
- **Record level (R-…):** MALFORMED, REQUIRED, GTIN-FORMAT, GTIN-CHECKDIGIT, GTIN-RESTRICTED, SKU-FORMAT, NAME-LENGTH, FIELD-LENGTH, PRICE-FORMAT, PRICE-NONPOSITIVE, PRICE-RANGE, PRICE-ABOVE-MRP, CURRENCY, CATEGORY, GST-RATE, HSN-FORMAT, URL, STATUS, UNIT-OF-MEASURE, DATE-FORMAT, DATE-RANGE, DATE-ORDER. They reject only that row.

### RuleLevel (`reason_code.rule_level`)
**FILE** (the whole file is refused or held) or **RECORD** (one row is rejected).

## Security

### Role (`api_client.role`, JWT role claim)
- **ADMIN:** everything, including approve and discard, partners and API clients.
- **OPERATOR:** triggers runs, uploads and retries.
- **VIEWER:** read only.
- **PARTNER:** limited to its own partner (upload, dry run, resubmit, its own runs, rejects and products).

ADMIN includes OPERATOR, which includes VIEWER.

## Notifications

### EventType (`notification.event_type`)
- **RUN_FAILED:** sent to ops.
- **RUN_QUARANTINED:** (not for uploads that wait for their uploader) sent to ops, plus partner contacts who asked for failure notices.
- **FILE_REJECTED:** sent to the partner contact and ops.
- **RUN_SUMMARY:** sent to the partner's summary contacts after every LOAD or RESUBMIT run.

### OutboxStatus (`notification.status`)
- **PENDING:** waiting, or being retried with backoff.
- **SENT:** published to SNS, or handed to the in-process publisher.
- **FAILED:** given up after 24 hours of retries. Health shows DEGRADED.

## Configuration enums (in `CatalogSyncProperties`, not stored)
- `PublisherType`: SNS or IN_PROCESS.
- `EmailDelivery`: SMTP or LOG.
- `SecretsProviderType`: LOCAL or AWS.
- `FolderMode`: SCHEDULED (nightly) or POLLING.
- `StorageType`: FILESYSTEM or S3.
