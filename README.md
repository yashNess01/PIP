# Catalog Sync Service

Spring Boot service that brings partner product catalogues (India, INR) into one product table. It takes files and pages from four channels (REST upload, S3, shared folder, partner API), validates every row, loads the good ones by hash upsert and keeps the bad ones with reason codes that partners can fix and resubmit.

It implements the design in *Catalog Sync Service Design v1.2* (`docs/` has the Markdown version).

| | |
|---|---|
| Runtime | Java 21, Spring Boot 4.2, Spring Integration 7.2 (Java DSL), virtual threads |
| Data | MySQL 8.4, Flyway runs the plain SQL files in `db/` |
| Locking | ShedLock on MySQL: one lock per partner (`catalog-sync:{CODE}`) and one per scheduled job |
| Alerts | Transactional outbox → SNS → SQS → SMTP (LocalStack + Mailpit locally, SES on AWS), or in-process |
| Security | API keys (SHA-256 hashed) or JWT (Keycloak locally, Cognito on AWS); roles ADMIN > OPERATOR > VIEWER, plus PARTNER |
| API | `/api/v1`, RFC 9457 problem responses, Swagger UI at `/swagger-ui.html` |

## Run it

### Option A: Docker Compose, no cloud emulator (quickest)

```bash
cd docker
cp .env.example .env
docker compose up -d --build
```

This starts MySQL, Mailpit, WireMock (FreshMart partner API mock), **two app replicas** and nginx in front of them.

| URL | What |
|---|---|
| http://localhost:8080/swagger-ui.html | API docs (through nginx) |
| http://localhost:8025 | Mailpit: every email the service sends |
| http://localhost:8089/__admin/mappings | WireMock mappings |
| localhost:3306 | MySQL (`catalog` / `catalog`, database `catalog_sync`) |

The `local-fs` profile keeps files on a shared volume, sends alerts in-process and reads secrets from configuration.

### Option B: with LocalStack (S3, SNS, SQS, Secrets Manager) and Keycloak

LocalStack has required a free auth token since March 2026. Put it in `docker/.env` as `LOCALSTACK_AUTH_TOKEN`, then run:

```bash
docker compose -f docker-compose.yml -f docker-compose.localstack.yml up -d --build
```

`docker/localstack/init-aws.sh` creates the buckets, the SNS topic, the SQS queue with its DLQ and raw delivery, and the FreshMart secret. It also drops a STABILO sample file into the inbound bucket.

Keycloak runs on http://localhost:8180 with the realm `catalog-sync`. Its users are `admin`, `operator`, `viewer` and `ambient` (a PARTNER user for AMBIENT). Each password is the user name followed by `-pass`.

```bash
TOKEN=$(curl -s -d grant_type=password -d client_id=catalog-sync-cli -d username=operator -d password=operator-pass \
  http://localhost:8180/realms/catalog-sync/protocol/openid-connect/token | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/runs
```

> The token issuer is `http://keycloak:8080/...`. To call the API with a token from your host, add `127.0.0.1 keycloak` to your hosts file and request the token from `http://keycloak:8180`, or use the API keys below.

### Option C: from the IDE

1. Start MySQL. One way is `docker compose up -d mysql mailpit` in `docker/`.
2. Run `CatalogSyncApplication` with the profile `local-fs` and the variables `DB_USER=catalog DB_PASSWORD=catalog`.

## Local API keys (seed data, local profiles only)

| Header `X-API-Key` | Role |
|---|---|
| `local-admin-key` | ADMIN |
| `local-operator-key` | OPERATOR |
| `local-viewer-key` | VIEWER |
| `local-ambient-key` | PARTNER, only partner AMBIENT |

The seed (`db/seed/R__local_sample_data.sql`) stores only the SHA-256 hashes. It is loaded by the `local` and `local-fs` profiles, and never on AWS. On AWS, create keys with `POST /api/v1/api-clients` (ADMIN). The key is shown once.

Seeded partners:

| Partner | Channel | Feed type | Notes |
|---|---|---|---|
| AMBIENT | upload | FULL | |
| STABILO | S3 | DELTA | |
| FRESHMART | partner API on WireMock | DELTA | column mapping |
| PAPERCO | shared folder | DELTA | German-style column names and decimal commas |

## Demo with curl

```bash
K='X-API-Key: local-ambient-key'
B=http://localhost:8080/api/v1

# 1. Supplier tools: template and rules
curl -H "$K" $B/templates/catalog.csv
curl -H "$K" $B/templates/rules

# 2. Dry run: report only, nothing is loaded (200)
curl -H "$K" -F file=@sample-files/ambient_full_valid_and_rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT&mode=validate"

# 3. Load (202 + runId), then read the run
curl -H "$K" -F file=@sample-files/ambient_full_valid_and_rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT"
curl -H "$K" $B/runs/<runId>                     # COMPLETED_WITH_REJECTS: 8 inserted, 2 rejected

# 4. Same file again -> 409 DUPLICATE_FILE

# 5. Rejects export: original columns + reject_ref + reasons. Fix the rows, keep reject_ref, resubmit:
curl -H "$K" $B/runs/<runId>/rejects/export -o rejects.csv
#    (correct the values in rejects.csv; the extra columns row_number, reason_codes, reason_messages are ignored)
curl -H "$K" -F file=@rejects.csv "$B/ingestions/uploads?partnerCode=AMBIENT&resubmitOf=<runId>"

# 6. Price change -> 1 updated, 9 unchanged, price history row
curl -H "$K" -F file=@sample-files/ambient_price_change.csv "$B/ingestions/uploads?partnerCode=AMBIENT"

# 7. Quarantine: too many rejects (F-THRESHOLD) or a truncated FULL feed (F-DEACT-GUARD)
curl -H "$K" -F file=@sample-files/ambient_quarantine.csv "$B/ingestions/uploads?partnerCode=AMBIENT"
curl -X POST -H 'X-API-Key: local-admin-key' $B/runs/<runId>/approve     # or /discard

# 8. Other channels on demand (the nightly job at 02:00 IST does the same)
curl -X POST -H 'X-API-Key: local-operator-key' -H 'Content-Type: application/json' -d '{"partnerCode":"FRESHMART"}' $B/runs
curl -X POST -H 'X-API-Key: local-operator-key' -H 'Content-Type: application/json' -d '{"partnerCode":"PAPERCO"}' $B/runs
```

Steps 6 and 7 assume the earlier steps ran in order, because AMBIENT is a FULL feed. Every run sends a RUN_SUMMARY email to the partner contact. Quarantines and failures also alert ops. All of it shows up in Mailpit.

## Database: plain SQL you can run directly

```
db/
  migration/V1__create_schema.sql        tables, keys, indexes (no enum lists here)
  migration/V2__enum_check_constraints.sql   every allowed enum value, one CHECK per column
  migration/V3__seed_reason_codes.sql    the reason code catalogue
  seed/R__local_sample_data.sql          local partners, contacts, API keys (local profiles only)
  install-all.sql / drop-all.sql         run everything / drop everything from the mysql client
```

```bash
mysql -uroot -p -e "CREATE DATABASE catalog_sync CHARACTER SET utf8mb4"
cd db && mysql -uroot -p catalog_sync < install-all.sql
```

Flyway applies the same files at startup. Maven copies them onto the classpath, so there is only one copy.

### Renaming an enum value, an enum, or a column

Enum columns are `VARCHAR` with a CHECK constraint, never MySQL `ENUM`, and every Java enum keeps its stored text in `dbValue()`. A rename therefore touches a known, short list of places:

| Change | Edit |
|---|---|
| Stored text of an enum value, e.g. `COMPLETED_WITH_REJECTS` → `PARTIAL` | `dbValue` in the Java enum (`domain/model/*`); the CHECK in `V2`; an `UPDATE` for existing rows |
| Add an enum value | Java enum constant; CHECK list in `V2` |
| Rename a Java enum or constant only | Java only; the database keeps its text |
| Column name | `V1`; the `@Column(name=...)` in `infrastructure/persistence/entity/*`; the SQL in `infrastructure/persistence/jdbc/*` (search the name) |
| Reason code | `ReasonCode` enum and `V3` (a unit test fails if they differ) |
| Partner-facing CSV header | `CanonicalField` (the template, rules download and parser follow) |

Before the first release, edit V1, V2 and V3 in place and recreate the database (`drop-all.sql`, then `install-all.sql`). After release, add a new `V4__...sql` instead, because Flyway checks that applied files don't change. Hibernate runs with `ddl-auto=validate`, so a column renamed in only one place stops the app at startup with a clear message.

Note that `row_number` is `row_num` in the schema, because `ROW_NUMBER` is reserved in MySQL 8.

## Tests

```bash
mvn verify            # unit tests + end-to-end tests on MySQL 8.4 in Testcontainers (needs Docker)
mvn verify -Pfast     # unit tests only
```

- **Unit tests:** GTIN rules, every record rule and reason code, the partner mapper (mapping, defaults, decimal comma), record hashing, the run state machine, threshold and guard maths, the CSV parser (quotes, newlines, BOM, bad rows), CSV formula-injection escaping, the reason-code enum against the V3 seed, and ArchUnit layering rules.
- **End-to-end (`IngestionEndToEndIT`):** these go through security and the Spring Integration flow on a real MySQL. They cover upload with rejects, the rejects export, duplicate 409, dry run, resubmit, price change with history, quarantine and discard, the deactivation guard, and the role and partner-scope matrix.

The JaCoCo report is written to `target/site/jacoco/index.html`.

## Configuration

All settings live under `catalog-sync.*` in `application.yml`. Every value has a default from the design:

| Setting | Default |
|---|---|
| `limits.upload-max` / `file-max` / `max-rows` | 5 MB / 10 MB / 10,000 |
| `defaults.reject-threshold-pct` / `deactivation-guard-pct` | 25 / 20 (overridable per partner) |
| `schedule.nightly-cron` | `0 0 2 * * *` (Asia/Kolkata) |
| `folder.mode` | `SCHEDULED` (nightly) or `POLLING` |
| `rate-limits.per-client-per-minute` / `dry-runs-per-partner-per-hour` | 60 / 20 |
| `retention.*` | rejects 90d, staging 7d, inactive products 180d, runs 365d, raw files 400d |
| `validation.categories` / `gst-rates` / `units` | configurable lists |

Profiles:

- `local`: LocalStack and Keycloak.
- `local-fs`: no emulator.
- `aws`: RDS, S3, SNS/SQS, Secrets Manager, SES SMTP, Cognito. Values come from environment variables, and Swagger is closed to non-admins.

## Code layout

```
domain/          plain Java: models, enums (DbEnum), rules, mapping, hashing, policies. No Spring.
application/     use cases: ingestion pipeline, runs, quarantine, outbox, queries, admin, ports
integration/     Spring Integration flow + gateway, CSV/NDJSON readers, folder/S3/API adapters, scheduled jobs
infrastructure/  JPA entities, JDBC repositories (bulk upsert), storage, SNS/SQS, ShedLock, secrets
security/        API key filter, JWT converter, roles, problem responses
api/             REST controllers (/api/v1), error handler
```

ArchUnit checks the layering. The domain has no framework imports, and the application layer uses ports, never the adapters.

## Known limits (by design, v1.2)

- A FULL snapshot must arrive complete in one run (one file of at most 10k rows, or an API pull). Multi-part file sets are future scope.
- Partner API contract: `GET {base}/products?page=N&size=S` or cursor paging, returning `{"items": [...], "nextCursor": ...}`.
- On Linux hosts, the bind-mounted `docker/inbound` folder must be writable by the container user, because processed files are moved to `processed/` or `error/`. Use `chmod -R a+rwX docker/inbound`.
