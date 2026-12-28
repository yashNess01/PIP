# Catalog Sync Service

Spring Boot service that brings partner product catalogues (India, INR) into one product table. It takes files and pages from four channels (REST upload, S3, shared folder, partner API), validates every row, loads the good ones by hash upsert and keeps the bad ones with reason codes that partners can fix and resubmit.

Documents: [docs/Catalog-Sync-Service-High-Level-Design.docx](docs/Catalog-Sync-Service-High-Level-Design.docx) (architecture, high-level and low-level design) and [docs/Catalog-Sync-Service-Demo-v3.docx](docs/Catalog-Sync-Service-Demo-v3.docx) (ER diagram, API flows, validation rules and demo steps). Call flows and the ER diagram as text: [docs/call-flow.md](docs/call-flow.md), [docs/er-diagram.md](docs/er-diagram.md).

| | |
|---|---|
| Runtime | Java 21, Spring Boot 4.2, Spring Integration 7.2 (Java DSL), virtual threads |
| Data | MySQL 8.4, Flyway runs the plain SQL files in `db/` |
| Locking | ShedLock on MySQL: one lock per partner (`catalog-sync:{CODE}`) and one per scheduled job |
| Alerts | Transactional outbox → SNS → SQS → SMTP (SES) on AWS; in-process on the laptop, with emails sent by SMTP or written to `data/mail` |
| Security | API keys (SHA-256 hashed) or JWT (Cognito on AWS, or the built-in `POST /api/v1/auth/token` locally); roles ADMIN > OPERATOR > VIEWER, plus PARTNER |
| API | `/api/v1`, RFC 9457 problem responses, Swagger UI at `/swagger-ui.html` |

## How it works

1. Data arrives: a file upload, a file in a folder or in S3, or a partner API.
2. The file is checked (type, size, header, duplicate) and a raw copy is kept.
3. Every row is validated. Good rows go to `staging_record`, bad rows to `rejected_record` with their reasons.
4. New products are inserted, changed ones updated, unchanged ones skipped. A price change adds a price history row.
5. The run gets a final status and the emails are queued.

**Source type** (`partner.source_type`) says where the data comes from. The upload API works for every partner, whatever its source type.

| Source | Where the data is read | On the laptop | Picked up by |
|---|---|---|---|
| `UPLOAD` | `POST /api/v1/ingestions/uploads` | same | the user only |
| `FOLDER` | shared folder | `data/inbound/<PARTNER>/` | client job or trigger (optional polling) |
| `S3` | `inbound/<PARTNER>/` in the S3 bucket | `data/storage/inbound/<PARTNER>/` | client job or trigger |
| `API` | the partner's REST API, no folder | built-in FreshMart stub | client job or trigger |

The folder and S3 paths differ only by `storage` on the laptop; a file in the wrong one is not found. Only `.csv` files are read. Afterwards a file moves to `processed/` (rows were read, also when the run has rejects or is on hold) or `error/` (the whole file was refused, or the run failed).

**Feed type** (`partner.feed_type`) says what a missing product means.

| Feed type | The partner sends | A product that is not in the file |
|---|---|---|
| `FULL` | the complete product list every time | is switched off (`INACTIVE`) |
| `PARTIAL` | only new or changed products | stays as it is; send `status=DISCONTINUED` to stop it |

**Who decides when something looks wrong**

| Situation | Upload | Automatic feed (nightly, trigger) |
|---|---|---|
| More rows rejected than the partner's threshold (25%) | Refused: 422 `TOO_MANY_REJECTS` with the rows to correct | `QUARANTINED`, an admin approves or discards |
| FULL file switches off more than the guard (20%), up to 50% | The uploader confirms or cancels within 24 hours | `QUARANTINED`, an admin decides |
| FULL file switches off more than 50% | An admin decides | `QUARANTINED`, an admin decides |

**Run statuses:** `IN_PROGRESS`, `SUCCEEDED`, `COMPLETED_WITH_REJECTS`, `QUARANTINED`, `DISCARDED`, `REJECTED_FILE`, `SKIPPED_DUPLICATE`, `VALIDATED` (dry run), `FAILED`.

## Run it

No Docker is needed. Locally the service runs as a plain Java app against a MySQL installed on the laptop (profile `local-fs`); AWS is optional (profile `aws-dev`, Option B).

### Option A: on the laptop (profile local-fs)

Needs only Java 21 and a MySQL 8.x (or 5.7) installed locally. Maven is not needed: the Maven wrapper (`mvnw`, `mvnw.cmd`) downloads it on first use.

1. Once, as MySQL root, create the test database and its `catalog` user. The application database (`pip`) is created by the app itself on the first start:
   ```powershell
   mysql -u root -p < scripts\local\create-database.sql      # or open the file in MySQL Workbench and run it
   ```
2. Start the service (PowerShell, from the project root):
   ```powershell
   .\scripts\local\run-local.ps1 -DbName pip -DbUser root -DbPassword root -Polling
   ```
   Use your own MySQL user and password. Without these parameters the script connects to the database `catalog_sync` as `catalog`, and that user has no rights on it. `-Polling` also watches `data\inbound\<PARTNER>` every 15 s.
   On macOS or Linux: `scripts/local/run-local.sh --polling`. If PowerShell blocks scripts, run `Set-ExecutionPolicy -Scope Process Bypass` in that window first.

What `local-fs` uses on the laptop:

| Concern | Local implementation |
|---|---|
| Shared folder channel | `data/inbound/<PARTNER>/`, moved to `processed/` or `error/` |
| S3 channel and raw archive | Files under `data/storage` (S3 channel files in `data/storage/inbound/<PARTNER>/`) |
| Partner API channel | A built-in stub of FreshMart's API at `/stub/partners/FRESHMART/products` (data in `src/main/resources/stub/partner-api/freshmart.json`), checked with the partner key from the secrets provider |
| Secrets | `LOCAL` provider: configuration or environment variables |
| Alerts | In-process publisher |
| Emails | Started with `run-local.ps1`: `EMAIL_DELIVERY=LOG`, every email goes to the log and to `data/mail`. Started from the IDE: sent through SMTP (Gmail by default) when `SMTP_PASSWORD` is set, otherwise written to `data/mail` |
| Login | API keys, or a JWT from the built-in `POST /api/v1/auth/token` |

Flyway creates the tables and the seed data at startup. `GET /actuator/info` shows which implementation is active for each of these.

To start again from an empty database, run `db/drop-all.sql` (or drop and re-create the database), then delete the `data` folder.

### Option B: laptop app against a real AWS account (aws-dev)

The app runs on the laptop with the local MySQL (as in Option A), but uses real S3, Secrets Manager and SNS to SQS in `ap-south-1`. This setup has not been run yet.

1. In AWS CloudShell: `bash scripts/aws/create-resources.sh <alert-email>`. It creates the buckets, queues, topic, secret, a least-privilege IAM user, a $5 budget, and writes `catalog-sync-aws.env`.
2. Download that env file and keep it outside the project folder. It holds an access key: never commit it.
3. On the laptop: `.\scripts\local\run-aws-dev.ps1 -EnvFile C:\Users\<you>\catalog-sync-aws.env`.
4. Remove everything afterwards with `bash scripts/aws/teardown.sh`.

### Option C: from the IDE

Run `CatalogSyncApplication` with the profile `local-fs`, against your local MySQL. The defaults in `application.yml` are database `pip`, user `root`, password `root`; set `DB_HOST`, `DB_NAME`, `DB_USER` or `DB_PASSWORD` if yours differ.

The `Dockerfile` is kept only as the deployment image for AWS (ECS Fargate, profile `aws`); it is not used locally.

## Local API keys (seed data, local profiles only)

| Header `X-API-Key` | Role |
|---|---|
| `local-admin-key` | ADMIN |
| `local-operator-key` | OPERATOR |
| `local-viewer-key` | VIEWER |
| `local-ambient-key` | PARTNER, only partner AMBIENT |

The seed (`db/seed/R__local_sample_data.sql`) stores only the SHA-256 hashes. It is loaded by the `local-fs` and `aws-dev` profiles, and never on AWS. On AWS, create keys with `POST /api/v1/api-clients` (ADMIN). The key is shown once.

Seeded partners:

| Partner | Channel | Feed type | Notes |
|---|---|---|---|
| AMBIENT | upload | FULL | |
| STABILO | S3 | PARTIAL | |
| FRESHMART | partner API (built-in local stub) | PARTIAL | API items use the template field names |
| PAPERCO | shared folder | PARTIAL | template CSV dropped in a folder |

**Add a partner** (ADMIN): `POST /api/v1/partners`, no SQL needed. Partners added by hand in the database keep working.

```bash
curl -X POST -H 'X-API-Key: local-admin-key' -H 'Content-Type: application/json' http://localhost:8080/api/v1/partners -d '{
  "code":"NEWCO","name":"New Co Stationery","feedType":"FULL","sourceType":"FOLDER",
  "contacts":[{"name":"Data team","email":"data@newco.example"}]}'
# 201, Location: /api/v1/partners/NEWCO; data/inbound/NEWCO/ is created for a FOLDER partner
```

- `code`: 2-40 characters, A-Z, 0-9 and `_`, starting with a letter; 409 `PARTNER_EXISTS` if taken.
- `sourceType` API also needs `apiBaseUrl`, `apiPagination` (PAGE or CURSOR), `apiAuthType` and, unless NONE, `apiSecretRef` (the secret's name; locally add the key under `catalog-sync.partner-secrets` or as an env var). Other sources must leave the `api*` fields out (400 `INVALID_PARTNER`).
- Thresholds default to `catalog-sync.defaults` (25% / 20%), `summaryMode` to EVERY_RUN, `enabled` to true.
- The partner's own API key is a second call: `POST /api/v1/api-clients` with role PARTNER and its `partnerCode`.
- Rotating a key (`POST /api/v1/api-clients/{clientId}/rotate`) gives a new key; the old key keeps working for 7 days (`ROTATED_KEY_GRACE`, the response shows `previousKeyExpiresAt`) and is then refused automatically.

## JWT login and the Postman collection

Every API accepts either the `X-API-Key` header or `Authorization: Bearer <JWT>`.

**Get a JWT** (profiles `local-fs` and `aws-dev`): exchange an API key for a token.

```bash
curl -X POST -H 'Content-Type: application/json' -d '{"apiKey":"local-operator-key"}' http://localhost:8080/api/v1/auth/token
# {"access_token":"eyJ...","token_type":"Bearer","expires_in":3600,"role":"OPERATOR","partner_code":null}
curl -H "Authorization: Bearer eyJ..." http://localhost:8080/api/v1/runs
```

The token is signed with HS256 and lives 60 minutes. Its role (and partner, for a PARTNER key) comes from the API client. Set your own signing secret with `LOCAL_JWT_SECRET` (at least 32 characters). This endpoint is switched off on AWS (use Cognito).

**Postman** (folder `postman/`):

1. Open the `postman/` folder in Postman; the collection is `Catalog Sync Service API (v1)`, one YAML file per request. No environment file is needed: every request carries its own values (`http://localhost:8080`, partner `ZUDIO`, the local API keys). Only values captured at run time (token, adminToken, runId, productId, partnerVersion, contactId, newApiKey) are collection variables, set by the request scripts. The requests use partner ZUDIO: create it once (`POST /api/v1/partners` with `{"code":"ZUDIO","name":"Zudio","feedType":"PARTIAL","sourceType":"UPLOAD"}`), or change the code in the requests.
2. In Postman Settings, set the working directory to this project folder, so the upload requests find `sample-files/`.
3. Run "0. Auth" first, or just send any request: the collection logs in by itself when the token is missing or expired (operator token for most requests, admin token for the Admin folder).
4. Folders follow the demo order: supplier tools, ingestion (dry run, upload, duplicate, resubmit, price change, quarantine), runs, products, rejects, admin, operations, and "Switch user" (PARTNER or VIEWER).

The resubmit request needs `rejects-fixed.csv`: save the response of "Export rejects as CSV" (the same file the run summary email attaches), correct the values in place, and save it under that name in the project folder.

## API overview

Full details are in Swagger UI. ADMIN can do everything OPERATOR can, and OPERATOR everything VIEWER can. PARTNER sees only its own data.

| Call | What it does | Role |
|---|---|---|
| `POST /auth/token` | Exchange an API key for a JWT | none |
| `GET /templates/catalog.csv`, `/templates/rules`, `/reason-codes` | Template, validation rules, reason codes | any login |
| `POST /ingestions/uploads` | Upload; `?mode=validate` dry run; `?resubmitOf={runId}` send corrected rows | OPERATOR, PARTNER |
| `POST /runs` | Pull a partner's S3, folder or API data now | OPERATOR |
| `GET /runs`, `/runs/{id}` | Run history and detail | VIEWER, PARTNER |
| `GET /runs/{id}/report`, `/runs/{id}/deactivations` | Upload result; products a waiting file would switch off | VIEWER, PARTNER |
| `GET /runs/{id}/rejects`, `/runs/{id}/rejects/export` | Rejected rows as JSON or as the CSV to correct | VIEWER, PARTNER |
| `GET /runs/{id}/file` | Original file | OPERATOR, PARTNER |
| `POST /runs/{id}/confirm`, `/cancel` | The uploader decides about the own waiting upload | OPERATOR, PARTNER |
| `POST /runs/{id}/approve`, `/discard` | Decide about any file on hold | ADMIN |
| `POST /runs/{id}/retry` | Run a `FAILED` run again | OPERATOR |
| `GET /products`, `/products/{id}` | Search products (default status ACTIVE) | VIEWER, PARTNER |
| `GET /products/{id}/price-history` | Price changes of one product, newest first, 20 per page (at most 200) | VIEWER, PARTNER |
| `GET /rejects` | Search rejected rows over all runs | VIEWER, PARTNER |
| `GET /partners`, `/partners/{code}` | Partner configuration | OPERATOR |
| `POST /partners`, `PUT /partners/{code}`, `/partners/{code}/contacts` | Create and change partners and contacts | ADMIN |
| `/api-clients` | Create, rotate and revoke API keys | ADMIN |

All paths start with `/api/v1`. Responses contain no links; build the next call from the `runId`. Other lists have 50 entries per page.

**Upload answers**

| Answer | Meaning |
|---|---|
| 200 `LOADED` / `LOADED_WITH_REJECTS` | Loaded; rejected rows are listed |
| 200 `CONFIRMATION_REQUIRED` / `ADMIN_APPROVAL_REQUIRED` | Nothing loaded yet, a decision is needed |
| 202 | Slower than 30 s (or `uploads.sync-response=false`, or the header `Prefer: respond-async`): read `/runs/{id}/report` |
| 409 `DUPLICATE_FILE` / `RUN_IN_PROGRESS` | Same content already processed / another run of this partner is active |
| 400 `INVALID_FILE_TYPE` / `FILE_TOO_LARGE` / `EMPTY_FILE` | Not a .csv (or a renamed Word, Excel or zip file) / over 200 MB / 0 bytes. Checked first: no run is created and no email is sent. Same for a dry run |
| 422 `FILE_REJECTED` / 422 `TOO_MANY_REJECTS` | Wrong header, no data rows, not UTF-8, too many rows / over the reject threshold |
| 429 | Rate limit, see `Retry-After` |

**Trigger answers** (`POST /runs` with `{"partnerCode":"STABILO"}`)

| Answer | Meaning |
|---|---|
| 202 `IN_PROGRESS` | `files` are being processed, one run per file. An API partner gets one `runId` instead |
| 200 `NO_FILES` | Nothing to load; `skipped` says why (too new, already taken, not .csv) |
| 409 `RUN_IN_PROGRESS` | Another run of this partner is active |
| 422 `FOLDER_NOT_FOUND` | The folder of a FOLDER partner does not exist. A missing S3 folder answers `NO_FILES` |
| 422 `NO_PULL_SOURCE` | The partner only uploads |
| 503 `SOURCE_UNAVAILABLE` | The folder or S3 cannot be read right now |

## Demo with curl

The expected results assume a new database, with the steps run in this order.

```bash
K='X-API-Key: local-ambient-key'
B=http://localhost:8080/api/v1

# 1. Supplier tools: template and rules
curl -H "$K" $B/templates/catalog.csv
curl -H "$K" $B/templates/rules

# 2. Dry run: report only, nothing is loaded (200)
curl -H "$K" -F file=@sample-files/ambient_full_valid_and_rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT&mode=validate"

# 3. Load: answers with the result (counts and rejected rows)
curl -H "$K" -F file=@sample-files/ambient_full_valid_and_rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT"
curl -H "$K" $B/runs/<runId>                     # COMPLETED_WITH_REJECTS: 8 inserted, 2 rejected

# 4. Same file again -> 409 DUPLICATE_FILE

# 5. Rejected-rows file (also attached to the summary email): one line per rejected row,
#    row_number, reject_ref, every template column as sent, error_description, how_to_fix. Fix the values, resubmit as it is:
curl -H "$K" $B/runs/<runId>/rejects/export -o rejects.csv
#    (correct the values in rejects.csv; on a resubmit row_number, error_description and how_to_fix are ignored)
curl -H "$K" -F file=@rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT&resubmitOf=<runId>"

# 6. Too many rejects: 422 TOO_MANY_REJECTS with the rows to correct, nothing is loaded
curl -H "$K" -F file=@sample-files/ambient_quarantine.csv "$B/ingestions/uploads?partnerCode=AMBIENT"

# 7. A FULL file with 3 of 10 products would switch off 7 (70%): 200 ADMIN_APPROVAL_REQUIRED, nothing is loaded
curl -H "$K" -F file=@sample-files/ambient_deactivation_guard.csv "$B/ingestions/uploads?partnerCode=AMBIENT"
curl -X POST -H 'X-API-Key: local-admin-key' $B/runs/<runId>/discard     # or /approve
#    Up to uploads.confirm-max-pct (50%) the answer is CONFIRMATION_REQUIRED and the uploader decides:
curl -X POST -H "$K" $B/runs/<runId>/confirm                             # or /cancel

# 8. New prices -> 9 updated (SKUs and prices differ), 1 new, 1 switched off (not in this FULL file), 7 price history rows
curl -H "$K" -F file=@sample-files/ambient_price_change.csv "$B/ingestions/uploads?partnerCode=AMBIENT"

# 9. Other channels on demand (client-job/ does the same at night)
curl -X POST -H 'X-API-Key: local-operator-key' -H 'Content-Type: application/json' -d '{"partnerCode":"FRESHMART"}' $B/runs
curl -X POST -H 'X-API-Key: local-operator-key' -H 'Content-Type: application/json' -d '{"partnerCode":"PAPERCO"}' $B/runs

# 10. S3 partner with 10 files: copy sample-files/stabilo-s3-test/*.csv to data/storage/inbound/STABILO/ first
curl -X POST -H 'X-API-Key: local-operator-key' -H 'Content-Type: application/json' -d '{"partnerCode":"STABILO"}' $B/runs
#     01-08 SUCCEEDED, 09 REJECTED_FILE (wrong header), 10 QUARANTINED (all rows rejected)
```

Files that were already loaded are skipped as duplicates (`SKIPPED_DUPLICATE`). To repeat a demo, change a value in the file or start with an empty database.

## Nightly job outside the application

`client-job/` is independent of the application. Each client has its own settings file and its own time (`SCHEDULE`, a cron line), so a time can change without a restart. Start it with `bash run-client-job.sh <client>`. Guide: [client-job/README.md](client-job/README.md).

## Scheduled jobs inside the application

All times are in `application.yml` (IST). A change needs a restart.

| Job | Setting | Default |
|---|---|---|
| Pull API / S3 / folder partners | `schedule.nightly-cron` (`NIGHTLY_CRON`) | off (`-`): `client-job/` starts the loads |
| Folder polling (only `folder.mode: POLLING`) | `folder.poll-interval` | 30s |
| Send waiting emails | `jobs.outbox-relay-every` | 10s |
| Crashed runs -> FAILED, one auto retry | `jobs.stale-run-check-every` | 5m |
| Rejects older than 7 days (`retention.rejects`) | `jobs.reject-cleanup-cron` | `0 30 3 * * *` |
| Staging rows, sent emails, raw files | `jobs.staging-cleanup-cron` | `0 45 3 * * *` |
| Products switched off over 180 days (deleted) | `jobs.inactive-product-purge-cron` | `0 0 4 * * SUN` |
| Run history older than 7 days (`retention.runs`) | `jobs.run-history-purge-cron` | `0 30 4 1 * *` |
| Old keys after rotation | `jobs.rotated-key-cleanup-cron` | `0 15 * * * *` |

Any `...-cron` set to `"-"` switches that one job off. `scheduling.enabled: false` switches **every** job above off
in that instance, including emails and crash recovery (used by the integration tests). How long data is kept is
`retention.*`. Deleting a run also deletes its file hash (`ingested_file`), so after `retention.runs` the same file
can be loaded again. To test a clean-up job now, set its cron to `"0 */2 * * * *"` (every 2 minutes) and restart.

## People: email + password login

Scripts and partner systems use **API keys**. People (a UI) log in with **email + password**. Both get the same JWT,
so roles (ADMIN, OPERATOR, VIEWER, PARTNER) and partner rules are the same.

| Step | Endpoint | Notes |
|---|---|---|
| Admin creates the user | `POST /api/v1/users` (ADMIN) | answer shows a **temporary password once**; only its BCrypt hash is stored |
| User sets own password | `POST /api/v1/auth/first-password` | email, temporary password, new password, confirm password; answers "Password changed successfully" with a JWT |
| Log in | `POST /api/v1/auth/login` | `{"email","password"}` gives the JWT; send it as `Authorization: Bearer ...` |
| Forgot password | `POST /api/v1/auth/forgot-password` | always 202; emails a link valid 30 min, one use (only its SHA-256 is stored) |
| Reset password | `POST /api/v1/auth/reset-password` | token from the email + new password |
| Log out | `POST /api/v1/auth/logout` (Bearer token from login) | ends every token of that user, on every device; API-key logins get 400 `LOGOUT_NOT_SUPPORTED` |
| List users | `GET /api/v1/users` (ADMIN) | no passwords |
| Disable / enable | `POST /api/v1/users/{email}/disable`, `/enable` (ADMIN) | disabled: login 403 `USER_DISABLED` |
| Admin resets a password | `POST /api/v1/users/{email}/reset-password` (ADMIN) | new temporary password shown once; must be changed at next login |
| Delete | `DELETE /api/v1/users/{email}` (ADMIN) | 204; reset links go too |

Passwords: 10-64 characters, at least one letter and one digit, not the email. Wrong email and wrong password get the
same 401 answer. 10 login tries a minute and 5 reset emails an hour per email (then 429). Tables: `app_user`,
`password_reset_token` (`db/migration/V6__app_users.sql`). Local test users (seed): `admin@local.test` / `Admin@12345`,
`operator@local.test` / `Operator@12345`, `ambient@local.test` / `Ambient@12345` (PARTNER AMBIENT),
`new.user@local.test` / `Temp@12345` (must set a new password first). Postman: `0. Auth` and `6. Admin > Users`.

A token from email login is checked against `app_user` on every call: it stops working at once when the user is
disabled or deleted, when the password changed after it was issued, or when the user logged out. An admin can't disable or delete their own
login (409 `CANNOT_CHANGE_OWN_USER`). Not built yet: account lock after wrong tries, change password while logged in. On AWS with Cognito this endpoint
set is off, like `/auth/token`.

## Emails

Emails are sent per run, so ten files give up to ten summaries. They are queued in the `notification` table and sent within about 10 seconds.

| Email | To | When |
|---|---|---|
| Run summary | Partner contacts with `notify_summary` | After a load, depending on `partner.summary_mode`: `EVERY_RUN`, `REJECTS_ONLY` (not for a clean run) or `OFF` |
| Alert: on hold, or file rejected | `OPS_EMAIL` and partner contacts with `notify_failures` | A run waits for an admin, or a whole file was refused (not when an upload goes back to its uploader for too many rejected rows) |
| Alert: run failed | `OPS_EMAIL` | Technical failure |

The summary shows the counts and the rejected rows grouped by reason. The single rows are in the attached CSV, which can be corrected and uploaded again with `?resubmitOf=<runId>`. Dry runs send no email.

## Database: plain SQL you can run directly

```
db/
  migration/V1__create_schema.sql        tables, keys, indexes (no enum lists here)
  migration/V2__enum_check_constraints.sql   every allowed enum value, one CHECK per column
  migration/V3__seed_reason_codes.sql    the reason code catalogue
  migration/V4__rename_feed_type_delta_to_partial.sql   feed type DELTA becomes PARTIAL
  migration/V5__upload_confirmation.sql  reason code F-DEACT-CONFIRM, text of F-THRESHOLD
  seed/R__local_sample_data.sql          local partners, contacts, API keys (local profiles only)
  install-all.sql / drop-all.sql         run everything / drop everything from the mysql client
```

```bash
cd db && mysql -uroot -p < install-all.sql      # creates catalog_sync if missing, then runs every file
```

The scripts use the database `catalog_sync`, the application uses `pip` by default. Set `DB_NAME=catalog_sync` to run the app on the scripts' database.

Flyway applies the same files at startup. Maven copies them onto the classpath, so there is only one copy.

**Safe to run again, on MySQL 8.x and 5.7.** Nothing is created twice:

- The database is created only if it does not exist: `CREATE DATABASE IF NOT EXISTS` in the scripts, and `createDatabaseIfNotExist=true` on the application's JDBC URL.
- Tables: `CREATE TABLE IF NOT EXISTS`. Their keys and indexes are declared inside the table, so they are skipped with it.
- CHECK constraints (V2) are added only when `information_schema` does not have them yet. MySQL 5.7 ignores CHECKs, so V2 skips them there.
- Reason codes (V3) skip codes that already exist. The local seed is an upsert.
- The SQL avoids MySQL 8-only syntax (`VALUES ... AS new`, `JSON_TABLE`), in the scripts and in the application's own queries.

When the application starts on a database that already has the tables (for example after `install-all.sql`) but no Flyway history, Flyway records a baseline at version 0 and runs V1 to V5, which change nothing. If an earlier start left a failed entry in `flyway_schema_history` ("Detected failed migration" or "checksum mismatch"), drop that one table and start again. Your data stays.

```sql
DROP TABLE flyway_schema_history;
```

### Tables and their Java classes

| Table | Entity (`entity/`) | Repository (`repository/`) | Bulk SQL (`repository/jdbc/`) |
|---|---|---|---|
| partner | PartnerEntity | PartnerRepository | |
| partner_contact | PartnerContactEntity | PartnerContactRepository | |
| api_client | ApiClientEntity | ApiClientRepository | |
| reason_code | ReasonCodeEntity | ReasonCodeRepository | |
| sync_run | SyncRunEntity | SyncRunRepository | RunJdbcRepository (counters, heartbeat) |
| ingested_file | IngestedFileEntity | IngestedFileRepository | RunJdbcRepository (race-safe INSERT IGNORE) |
| product | ProductEntity | ProductRepository | ProductUpsertJdbcRepository (hash upsert) |
| product_price_history | PriceHistoryEntity | PriceHistoryRepository | ProductUpsertJdbcRepository |
| staging_record | StagingRecordEntity (key: StagingRecordId) | StagingRecordRepository | StagingJdbcRepository (bulk insert, promotion) |
| rejected_record | RejectedRecordEntity | RejectedRecordRepository | RejectJdbcRepository |
| notification | NotificationEntity | NotificationRepository | |
| shedlock | none: owned by the ShedLock library | | |
| INT_METADATA_STORE | none: owned by Spring Integration (folder accept-once) | | |

High-volume writes go through JDBC batches for speed. Every table the service owns still has an entity, so Hibernate's `validate` checks each one against the SQL at startup.

### Renaming an enum value, an enum, or a column

Enum columns are `VARCHAR` with a CHECK constraint, never MySQL `ENUM`, and every Java enum keeps its stored text in `dbValue()`. A rename therefore touches a known, short list of places:

| Change | Edit |
|---|---|
| Stored text of an enum value, e.g. feed type `DELTA` → `PARTIAL` | `dbValue` in the Java enum (`enums/*`); a new migration that replaces the CHECK and updates the rows (example: `V4`) |
| Add an enum value | Java enum constant; a new migration that replaces the CHECK |
| Rename a Java enum or constant only | Java only; the database keeps its text |
| Column name | A new migration; the `@Column(name=...)` in `entity/*`; the SQL in `repository/jdbc/*` (search the name) |
| Reason code | `enums/ReasonCode` and a new migration (example: `V5`; a unit test fails if code and migrations differ) |
| Partner-facing CSV header | `enums/CanonicalField` (the template, rules download and parser follow) |

Never edit V1 to V5: Flyway refuses to start when an applied file changes. Add the next file, `V6__...sql`, and list it in `install-all.sql`. Hibernate runs with `ddl-auto=validate`, so a column renamed in only one place stops the app at startup with a clear message.

Note that `row_number` is `row_num` in the schema, because `ROW_NUMBER` is reserved in MySQL 8.

## Tests

```bash
mvn verify            # unit tests + end-to-end tests, both against local MySQL
```

The end-to-end tests connect to the `catalog_sync_it` schema created by `scripts/local/create-database.sql` (the test cleans and migrates it first), using the `catalog` / `catalog` credentials by default. Override with env vars if your local MySQL is set up differently:

```powershell
$env:IT_DB_URL="jdbc:mysql://localhost:3306/catalog_sync_it?allowPublicKeyRetrieval=true&useSSL=false"
$env:IT_DB_USER="catalog"; $env:IT_DB_PASSWORD="catalog"
.\mvnw.cmd verify
```

- **Unit tests:** one focused class per Review 1 validator (`GtinRuleTest`, `CurrencyRuleTest`, `PriceRuleTest`, `DateRulesTest`), validated configuration (`CatalogSyncPropertiesValidationTest`: a bad value stops startup), both secrets providers (`ConfigSecretsProviderTest`, `AwsSecretsManagerProviderTest` with a mocked AWS client and a fake clock for the 5-minute cache), GTIN rules, every record rule and reason code, the partner mapper (mapping, defaults, decimal comma), record hashing, the run state machine, threshold and guard maths, the CSV parser (quotes, newlines, BOM, bad rows), CSV formula-injection escaping, the reason-code enum against the migrations, and ArchUnit rules for the package layering.
- **End-to-end (`IngestionEndToEndIT`):** these go through security and the Spring Integration flow on a real MySQL. They cover upload with rejects, the rejects export, duplicate 409, dry run, resubmit, price change with history, quarantine and discard, the deactivation guard, the role and partner-scope matrix, currency and date rejects, and the shared folder (rows with rejects go to `processed/`, a bad header goes to `error/`).

The JaCoCo report is written to `target/site/jacoco/index.html`.

## Configuration

All settings live under `catalog-sync.*` in `application.yml` and bind to `CatalogSyncProperties`, a `@Validated` record. A wrong value (a threshold of 120%, an invalid cron, `secrets.provider=AWS` without AWS enabled) stops the application at startup with the property name and the reason. Every value has a default from the design:

| Setting | Default |
|---|---|
| `limits.upload-max` / `file-max` / `max-rows` | 200 MB / 250 MB / 1,000,000 (keep `spring.servlet.multipart.max-file-size` equal to `upload-max`). See [Big files](#big-files-up-to-1000000-rows) |
| `defaults.reject-threshold-pct` / `deactivation-guard-pct` | 25 / 20 (overridable per partner) |
| `uploads.sync-response` / `sync-timeout` | `true` (`UPLOAD_SYNC_RESPONSE`) / 30s: an upload answers with its result; `false` = always 202. Scheduled feeds always run in the background |
| `uploads.confirm-max-pct` / `confirm-expires-after` | 50 / 24h: up to this share the uploader confirms switching products off, above it an admin decides |
| `uploads.max-rows-in-response` | 20 |
| `schedule.nightly-cron` | `-` = built-in nightly job off (`NIGHTLY_CRON`); the loads are started by `client-job/`. `0 0 2 * * *` = built-in job at 02:00 IST |
| `folder.mode` | `SCHEDULED` (nightly) or `POLLING` |
| `rate-limits.per-client-per-minute` / `dry-runs-per-partner-per-hour` | 60 / 20 |
| `retention.*` | rejects 7d, staging 7d, inactive products 180d, runs 7d, raw files 400d |
| `validation.categories` / `gst-rates` / `units` | configurable lists |
| `validation.earliest-date` / `max-days-ahead` | 2000-01-01 / 365 (date rules) |
| `secrets.provider` | `LOCAL` (config / env vars) or `AWS` (Secrets Manager) |
| `notifications.email-delivery` | `SMTP` or `LOG` (`EMAIL_DELIVERY`) |

Profiles. `application.yml` is always loaded; the active profile adds its own `application-<profile>.yml`:

- `local-fs`: the laptop profile (Option A), **the one in use now**: local MySQL, files on disk, in-process alerts, partner API stub.
- `aws-dev`: laptop app with local MySQL and seed data, real S3, SNS/SQS and Secrets Manager (Option B).
- `aws`: RDS, S3, SNS/SQS, Secrets Manager, SES SMTP, Cognito. Values come from environment variables, and Swagger is closed to non-admins.

## Lombok (IDE setup)

The code uses Lombok to cut boilerplate: `@Getter`/`@Setter` on the JPA entities (never `@Data`, `@EqualsAndHashCode` or `@ToString`, which can trigger lazy loading and break entity identity), `@RequiredArgsConstructor` for constructor injection, and `@Slf4j` for loggers. DTOs stay Java records. Maven needs nothing extra: the Lombok annotation processor is configured in `maven-compiler-plugin`, and Lombok is left out of the runnable jar.

In IntelliJ IDEA: the Lombok plugin is bundled (check Settings > Plugins), then turn on Settings > Build, Execution, Deployment > Compiler > Annotation Processors > Enable annotation processing. Eclipse and STS need `java -jar lombok.jar` run once against the IDE. VS Code works with the Java extension pack.

## Code layout (where to find what)

Base package `com.company.catalogsync`:

```
CatalogSyncApplication.java      Spring Boot entry point
config/          @Configuration classes and CatalogSyncProperties (all catalog-sync.* settings)
controller/      REST controllers (/api/v1/...), ApiPaths
dto/request/     what the API and the services receive (requests, filters, commands)
dto/response/    what the API returns (views, page results)
service/         service interfaces: one per business area
service/impl/    their implementations (*ServiceImpl): ingestion, runs, promotion, quarantine,
                 queries, partner admin, API clients, housekeeping
ingestion/       the steps of one ingestion run: pipeline, file guard, record stager, run executor,
                 scheduled sources, rate limiter
entity/          JPA entities (one per table); entity/converter maps enums to their DB text
repository/      Spring Data JPA repositories
repository/jdbc/ JDBC repositories for bulk work (staging, upsert, rejects, run counters)
enums/           every enum (RunStatus, FeedType, ReasonCode, CanonicalField, ...) + DbEnum
model/           internal value objects (RunContext, RawRecord, CanonicalProduct, Violation, ...)
exception/       BusinessException, NotFoundException, ... and GlobalExceptionHandler (RFC 9457)
validation/      CanonicalFormat (the one file format), RuleEngine, GtinValidator, ValidationSettings; validation/rules/ one class per rule group
integration/flow/    Spring Integration flow and its gateway (the common path for every channel)
integration/parser/  CSV and NDJSON readers
integration/source/  inbound file sources: shared folder, S3
client/          partner API client (paging, retries)
scheduler/       @Scheduled jobs (optional nightly load, outbox relay, housekeeping, stale-run recovery)
notification/    outbox writer/relay, email, SQS consumer; notification/impl/ SNS or in-process publisher
storage/         ObjectStorage interface; storage/impl/ filesystem or S3
secrets/         SecretsProvider interface; secrets/impl/ AWS Secrets Manager or config
lock/            PartnerLock interface (one lock per partner); lock/impl/ ShedLock on MySQL
security/        API key filter, JWT converter, roles, SecurityConfig
client-job/      nightly script outside the application: one settings file and one schedule per client
scripts/local/   run on the laptop: create-database.sql, run-local.ps1 / .sh
util/            small helpers (CSV escaping, hashing, decimals, temp files, paging, threshold maths)
```

Typical changes:

- **A new endpoint:** add it in `controller/`, the method on the `service/` interface and in `service/impl/`, and the request/response records in `dto/`.
- **A new validation rule:** add a class in `validation/rules/`, a bean in `config/ValidationConfig`, a code in `enums/ReasonCode` and its row in a new migration.
- **A new table column:** add a migration, change the `entity/` class and, if bulk SQL touches it, `repository/jdbc/`.

`ArchitectureTest` (ArchUnit) keeps this layering in place:

- Controllers call service interfaces, never repositories or `*Impl` classes.
- `service/` contains only interfaces.
- `enums`, `dto`, `model` and `entity` depend on no service or repository.

## Known limits

- A FULL snapshot must arrive complete in one run (one file of at most 10k rows, or an API pull). Multi-part file sets are future scope.
- Partner API contract: `GET {base}/products?page=N&size=S` or cursor paging, returning `{"items": [...], "nextCursor": ...}`.
- Emails are sent per file. There is no single summary for all files of one trigger or nightly run.
- The client job waits up to 60 minutes (`WAIT_MINUTES`) when the application is down. After that the files stay in the folder for the next night; the problem is only in the log, no email is sent.

## Big files (up to 1,000,000 rows)

The client needs files of up to 1 million rows. Limits: upload 200 MB, folder/S3/API file 250 MB, 1,000,000 rows
(a 1,000,001-row file is refused with F-ROWS). A row of the template is about 150 bytes, so 1 million rows is about
140-170 MB.

What makes it work for big files:

- The file is read row by row and staged in chunks of 1,000; products are written in batches of 500, each in its own
  short transaction. The whole file is never held in memory (1,000,000 rows validated with a 128 MB heap).
- The duplicate check per chunk uses two index lookups (UNION) instead of `gtin IN (...) OR partner_sku IN (...)`.
  With OR, MySQL read every row already staged for the run once per chunk: staging 1,000,000 rows took 14 minutes
  instead of 1 minute.
- Staged rows are deleted in slices of 10,000, not one huge DELETE.
- The summary email counts the rejects per reason without loading the rows. Up to 20,000 rejected rows the CSV is
  attached; above that the email gives the `/rejects/export` link (an attachment that size would be refused by mail
  servers). The upload answer lists only the first 20 rejected rows.
- An upload of that size answers 202 after 30 s (`uploads.sync-timeout`) and finishes in the background; follow it
  with `GET /api/v1/runs/{runId}`.

Measured on 23 Dec 2026 on a test machine (2 CPUs, MySQL 8.0 with default settings: 128 MB buffer pool, binary
log on). The test ran the application's SQL with its batch sizes. It was not the full running application:

| Step | 1st load (1,000,000 new products) | Same file again (all unchanged) |
|---|---|---|
| Read + stage (chunks of 1,000) | 66 s | 48-56 s |
| Conflict checks and counts | 1 s | 11-13 s |
| Write products (2,000 batches of 500) | 190 s | 43 s (measured with a 1 GB buffer pool) |
| Delete staged rows | 45 s | 38 s |
| **Total database work** | **about 5 min** | **about 2.5 min** |

Reading and checking the rules for 1,000,000 rows took 7 s more. Not measured: the whole application end to end,
a file where most rows change price, the partner API feed with 1,000,000 rows, and two big files at the same time.
Test files: `sample-files/one-million/`.

