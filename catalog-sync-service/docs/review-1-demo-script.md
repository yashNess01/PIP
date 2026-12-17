# Review 1: demo script

Catalog Sync Service · Design v1.4 · for the first review with Vipin Ahuja

Review 1 covers three things:

1. Walk through the design document, the DB schema, the validated configuration and the Secrets Manager integration.
2. Demo the validators (GTIN, currency, price and date rules) and their unit tests.
3. Demo the Spring Integration file flow through REST upload and the shared folder, including reject handling.

Everything below runs on a laptop **without Docker**: MySQL installed locally, profile `local-fs`, secrets from environment variables, emails written to `data/mail`. Plan for about 45 minutes: 15 for the design, 10 for the validators, 15 for the flows and 5 for questions.

---

## 0. Before the call (do this the day before, then again 30 minutes before)

| Check | How | Expected |
|---|---|---|
| Java 21 | `java -version` | `21.x` |
| MySQL running | `mysql -u catalog -pcatalog -e "select version()"` | `8.x` |
| Databases exist (first time only) | `mysql -u root -p < scripts\local\create-database.sql` | no error |
| Build and unit tests | `.\mvnw.cmd -Pfast verify` | `Tests run: 167, Failures: 0` and `BUILD SUCCESS` |
| End-to-end tests on local MySQL (optional, about 1 minute) | see section 3.4 | `Tests run: 11, Failures: 0` |
| Fresh demo database | `mysql -u root -p -e "DROP DATABASE catalog_sync; CREATE DATABASE catalog_sync CHARACTER SET utf8mb4"` and delete the `data` folder | the demo expects an empty AMBIENT catalog |
| Start the service | `.\scripts\local\run-local.ps1 -Polling` | `Secrets provider: LOCAL (...)` then `Started CatalogSyncApplication` |

Open these before you share your screen:

- The Word design document `Catalog_Sync_Service_Design_v1.4.docx` (press F9 after Ctrl+A once to refresh the table of contents).
- The IDE with the project. Pin these files as tabs: `CatalogSyncProperties.java`, `SecretsProvider.java`, `InfrastructureConfig.java`, `validation/rules/` (GtinRule, CurrencyRule, PriceRule, DateRules), `IngestionFlowConfig.java`, `FolderFileSource.java`, `db/migration/V1__create_schema.sql`.
- A browser on http://localhost:8080/swagger-ui.html (it is Review 2 material, but handy if asked).
- A second PowerShell window in the project folder for `.\scripts\local\demo-review1.ps1`.
- File Explorer on `data\inbound\PAPERCO` and `data\mail`.

If PowerShell refuses to run scripts: `Set-ExecutionPolicy -Scope Process Bypass` in that window.

---

## 1. Design document walkthrough (about 15 minutes)

Open the Word document and move section by section. Say the point, show the figure, move on. These are the talking points.

### 1.1 The problem and the one sentence answer (section 1, 2)

- "Partners send catalogues in four ways and in different shapes. Today nothing stops bad data, and when a product does not update nobody can tell the partner which row failed and why."
- "The service takes every channel through **one Spring Integration flow**: guard the file, archive it, parse, map, validate, stage, then promote. Bad rows are kept with a reason code the partner can fix and resubmit."
- Rules were not given (no FRD), so I defined them: show Table 11 (record rules) and Table 10 (file rules).

### 1.2 Architecture (section 5, Figures 1 and 2)

- AWS target and local equivalent side by side (Table 3). "Every cloud dependency sits behind an interface: `ObjectStorage`, `NotificationPublisher`, `SecretsProvider`, `PartnerLock`. The profile picks the implementation, so the same jar runs on my laptop and on ECS."
- One local mode, **no Docker** (profile `local-fs`), because the company laptop cannot install Docker: local MySQL, files on disk, in-process alerts, emails to `data/mail`, and a built-in stub of the FreshMart partner API. AWS is shown with the real account (`aws-dev`).
- Key decisions (Table 5): staging then promote (never half load a file), SHA-256 hash upsert (count inserted, updated, unchanged; write price history only on change), ShedLock per partner, transactional outbox for alerts.

### 1.3 Ingestion flow (section 7, Figure 3)

- Channels (Table 7): REST upload and manual trigger on demand; S3, shared folder and partner API on the nightly cron at 02:00 IST; folder polling optional.
- Steps (Table 8). Point at `IngestionFlowConfig.java` to show it is real Spring Integration Java DSL: `IntegrationFlow.from("ingestChannel")`, `handle` steps, a `filter` that sends decided runs (duplicate, bad header) straight to `finalizeChannel`, a `route` on run mode (dry run vs load), and an `errorChannel` on the gateway that marks the run FAILED.

### 1.4 DB schema (section 14, Figure 9, `db/migration`)

Show the ER diagram, then `V1__create_schema.sql`. 13 tables:

| Group | Tables | Say |
|---|---|---|
| Configuration | `partner`, `partner_contact`, `api_client`, `reason_code` | Partner holds feed type, channel, thresholds and only the **name** of its secret (`api_secret_ref`). API keys are stored as SHA-256 hashes. |
| Run history | `sync_run`, `ingested_file` | One row per run with every count, status, error, who triggered it and which instance ran it. `ingested_file` makes duplicate files impossible (unique partner + file hash). Kept 12 months. |
| Catalogue | `product`, `product_price_history` | Unique (partner, gtin) and (partner, sku). `record_hash` drives the upsert. `CHECK (price <= mrp)` and, new in v1.4, `CHECK (discontinue_date >= launch_date)` are the database twins of the rules. Optimistic `version`. |
| Processing | `staging_record`, `rejected_record` | Staging holds validated rows until the whole file passes the threshold. Every reject keeps row number, raw row, all reasons as JSON and a `reject_ref` used to resubmit. |
| Infrastructure | `notification`, `shedlock`, `INT_METADATA_STORE` | Outbox for alerts in the same transaction as the run; ShedLock for the distributed lock; Spring Integration metadata store so a folder or S3 file is claimed once across instances. |

Points worth saying:

- Plain SQL files you can run in MySQL directly (`db/install-all.sql`), and Flyway runs the same files at startup. Hibernate is `ddl-auto=validate`, so a column renamed in only one place stops startup.
- Enum columns are `VARCHAR` with `CHECK` constraints (`V2`), not MySQL `ENUM`, so adding a value is a one-line change.
- Full column names (`unit_of_measure`, not `uom`), and `row_num` because `ROW_NUMBER` is reserved in MySQL 8.

### 1.5 Validated configuration (section 20.3, `CatalogSyncProperties.java`)

Show the class:

- One immutable record bound to `catalog-sync.*`, annotated `@Validated`, with Jakarta constraints on each field (`@Min`, `@DecimalMax("100")`, `@Email`, `@Pattern`) and `@AssertTrue` methods for rules across fields (upload-max ≤ file-max, valid cron, valid time zone, SNS needs a topic ARN, `secrets.provider=AWS` needs AWS enabled).
- Every default sits next to its field with `@DefaultValue`, so overriding one key never zeroes its neighbours.

**Live demo of fail fast** (stop the service first with Ctrl+C, or use another port):

```powershell
$env:SPRING_PROFILES_ACTIVE="local-fs"; $env:SERVER_PORT="8099"
java -jar target\catalog-sync-service-0.1.0-SNAPSHOT.jar --catalog-sync.defaults.reject-threshold-pct=120 --catalog-sync.schedule.nightly-cron="0 0 25 * * *"
```

Expected (and it never touches the database):

```
APPLICATION FAILED TO START
Binding to target com.company.catalogsync.config.CatalogSyncProperties failed:
    Property: catalog-sync.defaults.rejectThresholdPct
    Value: "120"
    Reason: must be less than or equal to 100

    Property: catalog-sync.schedule.nightlyCronValid
    Value: "false"
    Reason: nightly-cron must be a valid 6-field Spring cron expression, e.g. "0 0 2 * * *"
```

Say: "A wrong value fails at startup with the property name, not at 2 AM in the nightly run." Then show the test `CatalogSyncPropertiesValidationTest`: 15 bad values, each must stop the context and name the problem.

Per-partner settings that change at runtime (`PUT /api/v1/partners/{code}`) are validated by Bean Validation on the request (`PartnerUpdateRequest`: thresholds 0 to 100).

### 1.6 Secrets Manager integration (section 16.3)

Show `SecretsProvider.java`, then `InfrastructureConfig.secrets(...)`:

- One interface, `get(secretName)`. Callers (the partner API client) only know the secret **name**, which is stored on the partner: `catalog-sync/partners/FRESHMART`.
- `catalog-sync.secrets.provider` chooses the implementation, with **no silent fallback**:
  - `AWS` (profiles `aws` and `aws-dev`): `AwsSecretsManagerProvider`, AWS SDK v2, 5-minute cache so rotation is picked up without a restart. A missing secret is empty and the run is rejected with a clear message; any other AWS error (access denied) is thrown, never hidden.
  - `LOCAL` (profile `local-fs`, this laptop): `ConfigSecretsProvider`, reads `catalog-sync.partner-secrets.<name>` or the environment variable `CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART`. `run-local.ps1` sets it; nothing is committed.
- Database and SMTP passwords: on AWS the ECS task definition injects them from Secrets Manager as environment variables (`valueFrom` the secret ARN); locally they are plain environment variables.

Show it live:

```powershell
curl.exe -s http://localhost:8080/actuator/info
```

```json
{"catalogSync":{"instanceId":"...","market":"IN/INR/Asia/Kolkata","storage":"FILESYSTEM",
 "secretsProvider":"LOCAL (catalog-sync.partner-secrets / CATALOG_SYNC_SECRET_* environment variables)",
 "notificationPublisher":"IN_PROCESS","emailDelivery":"LOG","folderMode":"POLLING","nightlyCron":"0 0 2 * * * Asia/Kolkata"}}
```

Then the tests: `AwsSecretsManagerProviderTest` (mocked AWS client: lookup by id, cache for 5 minutes then picks up the rotated value, missing secret is empty, access denied is thrown) and `ConfigSecretsProviderTest`.

Why not Spring Cloud AWS or Jasypt: see Q&A.

---

## 2. Validators and their unit tests (about 10 minutes)

### 2.1 The rules (show the code)

Each rule group is one class in `validation/rules/`, registered as a bean in `ValidationConfig`. The engine runs every rule and **collects all failures of a row**, not only the first. Lists and limits come from configuration, so a GST change needs no release. `validation` has no Spring imports (ArchUnit checks it), so the rules are plain Java and fast to test.

| Rule | Codes | What it checks |
|---|---|---|
| `GtinRule` + `GtinValidator` | R-GTIN-FORMAT, R-GTIN-CHECKDIGIT, R-GTIN-RESTRICTED | Exactly 12 digits, 0-9 only; GS1 mod-10 check digit (the message gives the expected digit); not all zeros and not a restricted-circulation number (first digit 2 or 4). Stored as sent; unique per partner (DB unique key on partner_id + gtin). |
| `CurrencyRule` | R-CURRENCY | Optional. Must be an ISO 4217 code, and must be INR. Says which: "RS is not an ISO 4217 currency code" vs "USD is not accepted; send prices in INR". Case and spaces ignored; empty means INR. |
| `PriceRule` | R-PRICE-FORMAT, R-PRICE-NONPOSITIVE, R-PRICE-RANGE, R-PRICE-ABOVE-MRP | Plain decimal, at most 2 places (no thousand separators or ₹); greater than 0; at most the ceiling (₹1,00,00,000); selling price ≤ MRP (it is illegal to sell above MRP in India). Price is compared with MRP only when both are valid, to avoid noise. |
| `DateRules` | R-DATE-FORMAT, R-DATE-RANGE, R-DATE-ORDER | `launch_date` and `discontinue_date`, both optional. Strict ISO `yyyy-MM-dd` and a real calendar date (`2026-02-30`, `2025-02-29`, `2026-4-1`, `01-04-2026` are all rejected); from 2000-01-01 to 365 days after today **in IST**; discontinue on or after launch. |

### 2.2 Run the focused tests

In the IDE, run the four test classes (they have readable display names), or from the terminal:

```powershell
.\mvnw.cmd -q -Pfast test "-Dtest=GtinRuleTest,CurrencyRuleTest,PriceRuleTest,DateRulesTest,GtinValidatorTest"
```

Expected: `Tests run: 81, Failures: 0` across the five classes (15 GTIN rule, 14 GTIN validator, 12 currency, 19 price, 21 date). Point out:

- Parameterised cases with the value in the test name, e.g. `"2026-02-30" -> R-DATE-FORMAT`, `price "1,299.00" -> R-PRICE-FORMAT`.
- `DateRulesTest` uses a fixed `Clock` (9 Dec 2026, IST), so the range test never breaks next year, and `todayIsTakenInIndianTimeNotUtc` shows why the time zone matters (20:00 UTC is already the next day in India).
- `ReasonCodeSeedTest` fails if a code exists in Java but not in the `reason_code` table (V3), or the other way round.

### 2.3 Show them through the API (dry run, nothing loaded)

Run `.\scripts\local\demo-review1.ps1` steps 1 to 3, or by hand:

```powershell
$K = "X-API-Key: local-ambient-key"
curl.exe -s -H $K http://localhost:8080/api/v1/templates/rules            # rules download, generated from the rule classes
curl.exe -s -H $K -F "file=@sample-files/ambient_validator_showcase.csv" "http://localhost:8080/api/v1/ingestions/uploads?partnerCode=AMBIENT&mode=validate"
```

`sample-files/ambient_validator_showcase.csv` has 13 rows: 2 valid and 11 that each break one rule. Expected answer (200, synchronous):

```json
{"status":"VALIDATED","counts":{"total":13,"valid":2,"rejected":11,"inserted":0,...},
 "rejectRatio":84.62,"rejectThresholdPct":25.00,"wouldBeQuarantined":true, ...}
```

Then `GET /api/v1/runs/{runId}/rejects` (the script prints it as a table):

| Row | GTIN | Code | Message |
|---|---|---|---|
| 4 | 890123456 | R-GTIN-FORMAT | gtin 890123456 must be exactly 12 digits (0-9 only) |
| 5 | 901234563044 | R-GTIN-CHECKDIGIT | gtin 901234563044: check digit should be 3 |
| 6 | 201234567899 | R-GTIN-RESTRICTED | gtin 201234567899 is not a globally unique GTIN |
| 7 | 901234563067 | R-CURRENCY | currency USD is not accepted; send prices in INR |
| 8 | 901234563074 | R-CURRENCY | currency RS is not an ISO 4217 currency code |
| 9 | 901234563081 | R-PRICE-FORMAT | price 1799.999 is not a plain decimal with at most 2 decimal places |
| 10 | 901234563098 | R-PRICE-NONPOSITIVE | price 0.00 must be greater than 0 |
| 11 | 901234563104 | R-PRICE-ABOVE-MRP | price 1299.00 exceeds mrp 999.00 |
| 12 | 901234563111 | R-DATE-FORMAT | launch_date 2026-02-30 is not a valid date in yyyy-MM-dd format |
| 13 | 901234563128 | R-DATE-RANGE | launch_date 1999-12-31 must be between 2000-01-01 and 2027-12-09 |
| 14 | 901234563135 | R-DATE-ORDER | discontinue_date 2026-05-01 is before launch_date 2026-06-01 |

(Row numbers count the header as row 1, like a spreadsheet. The upper date follows the day you run it.)

Say: "A dry run is the supplier's self-check. It runs the same flow, stores the report, and is not recorded as processed, so the same file can be loaded later."

---

## 3. Spring Integration file flow with rejects (about 15 minutes)

Continue `demo-review1.ps1` from step 4. Each step below gives the command it runs and what you should see.

### 3.1 REST upload with rejects

```powershell
curl.exe -s -H $K -F "file=@sample-files/ambient_full_valid_and_rejects.csv" "http://localhost:8080/api/v1/ingestions/uploads?partnerCode=AMBIENT"
curl.exe -s -H $K http://localhost:8080/api/v1/runs/<runId>
```

- The upload waits for the result and answers **200** with the counts and the rejected rows. A file that takes longer than `uploads.sync-timeout` (30 s), or `uploads.sync-response=false`, gives **202 Accepted** with a `runId` and finishes in the background.
- The run ends `COMPLETED_WITH_REJECTS`, "Loaded with 2 rejected rows": total 10, valid 8, rejected 2, inserted 8. Top reasons R-GTIN-CHECKDIGIT and R-PRICE-ABOVE-MRP.
- Walk through what happened, pointing at `IngestionFlowConfig`: file guard (size, type, UTF-8, header, duplicate) → archive the raw file to `data/storage/raw/AMBIENT/<date>/<runId>_<file>` → stream and parse in chunks of 1,000 → map → validate → stage the good rows, write rejects → 20% rejected is under the 25% threshold → promote by hash → finalise run, outbox event, RUN_SUMMARY email.

### 3.2 Duplicate file

The same upload again answers **409** `DUPLICATE_FILE` with `originalRunId`. SHA-256 of the content per partner, enforced by a unique key on `ingested_file`.

### 3.3 Rejects export and resubmit only the fixed rows

```powershell
curl.exe -s -H $K "http://localhost:8080/api/v1/runs/<runId>/rejects/export" -o rejects.csv
```

The export is the same file the run summary email attaches: one line per rejected row with `row_number`, `reject_ref`, every template column as the partner sent it, then `error_description` (what is wrong) and `how_to_fix` (the fix in one line); cells are escaped against CSV formula injection. A resubmit accepts the file as it is and ignores the information columns. The script fixes the two rows (check digit 1 → 0, price 1299 → 899) and resubmits:

```powershell
curl.exe -s -H $K -F "file=@rejects-fixed.csv" "http://localhost:8080/api/v1/ingestions/uploads?partnerCode=AMBIENT&resubmitOf=<runId>"
```

Expected: a `RESUBMIT` run that `SUCCEEDED` with 2 inserted, and the original run now shows rejects `open=0, resolved=2`. A resubmit never deactivates products, even for a FULL feed partner.

### 3.4 Shared folder: rows with rejects, and a bad file

Every partner sends the one canonical template; there is no per-partner column mapping. PaperCo's feed uses the template header, and a file with any other header (for example the partner's own names `EAN`, `Item Code`) is refused as a whole with F-HEADER.

The script copies two files into `data\inbound\PAPERCO`:

- `paperco_folder_feed.csv`: 5 rows, one with an unknown category `STAT-XYZ`.
- `paperco_bad_header.csv`: a header that is not the template (refused with F-HEADER, moved to `error/`).

With `-Polling` the folder is scanned every 15 seconds (only `*.csv`, not hidden, not `*.tmp`, unchanged for 5 seconds, claimed once across instances through the JDBC metadata store). Without polling, the nightly job does it, or trigger it now:

```powershell
'{"partnerCode":"PAPERCO"}' | Set-Content -Encoding ascii trigger.json
curl.exe -s -H "X-API-Key: local-operator-key" -H "Content-Type: application/json" --data-binary "@trigger.json" http://localhost:8080/api/v1/runs
```

Expected after about 20 seconds (show File Explorer):

```
data\inbound\PAPERCO\processed\20261209T...._paperco_folder_feed.csv
data\inbound\PAPERCO\error\20261209T...._paperco_bad_header.csv
```

| File | Status | Text |
|---|---|---|
| paperco_folder_feed.csv | COMPLETED_WITH_REJECTS | Loaded with 1 rejected rows (4 inserted, R-CATEGORY) |
| paperco_bad_header.csv | REJECTED_FILE | File rejected (F-HEADER): nothing was loaded. Fix the file and send it again. |

Say: "Rows read, even with rejects, means processed/. A file refused as a whole, or a failed run, means error/. Either way the raw file is archived and the run and its rejects are in the database."

### 3.5 Emails

Open `data\mail`. Every run sent a RUN_SUMMARY to the partner contact; the refused file also alerted ops. Example:

```
To: ops@paperco.example
Subject: Catalog update for PaperCo Supplies: File rejected (F-HEADER): nothing was loaded. ...
Detail: required column gtin is missing; required column partner_sku is missing; ...
```

A summary for a run with rejected rows groups them by reason, with the number of rows and how to fix it, and attaches a CSV of every rejected row. With log delivery each email is saved three ways: `.txt` (plain text and attachment names), `.html` (open it in a browser to see what the supplier sees) and `.eml` (the full email with the CSV; opens in Outlook). To show it, upload `sample-files/ambient_email_rejects_demo.csv` (13 rows, 3 rejected = 23%, under the threshold): rows 4, 7 (two problems) and 11.

Say: "The supplier never has to look up a reason code. Each row says what was wrong and what to send instead, and the CSV lets them fix everything in Excel. The event on the bus still carries counts only; the rows are read from the database and go only to that partner's own contacts."

Locally this is the log delivery (`EMAIL_DELIVERY=LOG`) because there is no SMTP server on the laptop; on AWS it goes through SNS → SQS → SES.

### 3.6 Proof that it is tested, not only demoed

`IngestionEndToEndIT` runs 11 ordered scenarios through the security chain and the real Spring Integration flow on a real MySQL: upload with rejects and export, duplicate 409, dry run, resubmit, price change with history, quarantine and discard, deactivation guard, the role matrix, currency and date rejects, and both shared-folder cases. Without Docker it uses the local MySQL:

```powershell
$env:IT_DB_URL="jdbc:mysql://localhost:3306/catalog_sync_it?allowPublicKeyRetrieval=true&useSSL=false"
$env:IT_DB_USER="catalog"; $env:IT_DB_PASSWORD="catalog"
.\mvnw.cmd verify
```

Expected: `Tests run: 167` unit and `Tests run: 11` end-to-end, `BUILD SUCCESS`.

---

## 4. If something goes wrong during the demo

| Symptom | Fix |
|---|---|
| `Access denied for user 'catalog'` | Run `scripts\local\create-database.sql` as root, or pass `-DbUser root -DbPassword <pwd>` to `run-local.ps1` |
| `Port 8080 already in use` | `run-local.ps1 -Port 8081`, and `demo-review1.ps1 -Base http://localhost:8081` |
| Upload answers 409 on the first try | The database is not fresh. Renaming the file does not help (duplicates are detected by content); reset the database (section 0) |
| Folder file not picked up | It must be `.csv`, not open in Excel, and unchanged for 5 s. Check `folderMode` in `/actuator/info`; without polling, trigger with `POST /api/v1/runs` |
| AMBIENT run is QUARANTINED in step 4 | More than 25% rejected because earlier rows changed the FULL feed. Reset the database and run the steps in order |
| `mvnw` cannot download Maven | Company proxy: set `MAVEN_OPTS=-Dhttps.proxyHost=... -Dhttps.proxyPort=...`, or use an installed Maven (`mvn`) |
| `curl` behaves oddly in PowerShell 5 | Use `curl.exe`, not `curl` (an alias for Invoke-WebRequest) |

---

## 5. Likely reviewer questions and answers

**Design and requirements**

- *There was no FRD. How did you decide the rules?*
  From the domain: GS1 rules for GTIN, Indian pricing law (selling price ≤ MRP), INR only for a single-country catalogue, GST rate list after the September 2025 change, and failure modes I expect from real partner files (decimal commas, Excel dates, truncated FULL feeds). Every rule has a code, a partner-facing message and an action in the `reason_code` table, and is downloadable as `GET /templates/rules`.
- *Why staging then promote instead of writing rows as you go?*
  So a bad file is never half loaded. The threshold (25%) and the deactivation guard (20%) are checked on the whole file first; above them the run is QUARANTINED for an admin to approve or discard.
- *Why a hash instead of comparing columns?*
  One indexed comparison per row, accurate inserted/updated/unchanged counts, and price history only when the price really changed. Values are normalised before hashing so `48999` and `48999.00` are the same.

**Schema**

- *Why VARCHAR + CHECK instead of ENUM?*
  Adding or renaming a value is one line in V2 and the Java enum; MySQL ENUM needs a table rebuild and sorts by position.
- *Why no foreign keys from product to sync_run?*
  So purging a year of run history never blocks on, or cascades into, the catalogue. Rejects do cascade with their run.
- *How do you change the schema after go-live?*
  A new `V4__...sql`. Flyway refuses edited applied files, and Hibernate `validate` stops startup if code and schema disagree.

**Validated config**

- *What happens if someone sets a bad value in production?*
  The task does not start; ECS keeps the previous tasks running and the deployment fails with the property name in the log. Nothing reaches the nightly run.
- *Why a record and not @Value fields?*
  One typed, immutable object, validated once at bind time, documented in one place, and easy to construct in tests. `@Value` is scattered and unvalidated.
- *Why `@DefaultValue` instead of defaults in the constructor?*
  With constructor defaults, setting only one key of a group gave its siblings 0 or null. With `@DefaultValue` each field keeps its own default; the validation tests caught exactly that case.

**Secrets**

- *Where is Secrets Manager in the code?*
  `AwsSecretsManagerProvider` behind the `SecretsProvider` interface, chosen by `catalog-sync.secrets.provider=AWS` in the `aws` and `aws-dev` profiles. The laptop profile `local-fs` uses `LOCAL`; `/actuator/info` shows which is active.
- *Why not Spring Cloud AWS `spring.config.import=aws-secretsmanager:`?*
  It loads secrets once at startup as properties. Partner keys rotate, so I read them on use with a 5-minute cache through one SDK call, and keep the dependency small. For DB and SMTP credentials, ECS injects the secret into the environment, which is the AWS-recommended pattern for task definitions.
- *Why not Jasypt?*
  Jasypt encrypts values in the properties file, but the decryption password must still be supplied, so it moves the secret rather than removing it. Environment variables locally and Secrets Manager on AWS are simpler and standard. Jasypt or Vault could be added as another `SecretsProvider` without touching callers.
- *What if Secrets Manager is down or access is denied?*
  The exception is not swallowed: that partner's run fails with a clear error and the RUN_FAILED alert goes to ops; other partners continue. A missing secret stops that partner's run with a clear message naming the secret, instead of calling the partner unauthenticated.
- *Is there a fallback from AWS to local values?*
  No, on purpose. A silent fallback could make production run with a stale local key without anyone noticing.

**Validators**

- *Why reject `2026-4-1` when it is clearly a date?*
  One strict format keeps the contract simple and avoids day/month ambiguity (`01-04-2026` is 1 April in India, 4 January in the US). Excel exports are the usual cause, and the message tells the partner the format.
- *Why "today" in IST?*
  The market is India; a partner uploading at 01:00 IST must not be told the date is in the future because the server runs on UTC. `DateRulesTest.todayIsTakenInIndianTimeNotUtc` covers it.
- *What about GTIN-8, GTIN-13 or GTIN-14?*
  Not accepted: the catalog takes exactly one form, 12 digits (0-9). Anything else is R-GTIN-FORMAT, so the same product can never exist under two keys.
- *Can two partners sell the same GTIN?*
  Yes. A GTIN is unique per partner (unique key on `product (partner_id, gtin)`), so two partners can each offer the same product. Inside one file, a repeated GTIN is R-DUP-IN-FILE (identical row) or R-DUP-CONFLICT (different content).
- *Why does a row with two problems show both?*
  The engine runs every rule and stores all reasons, so the partner fixes the row once. Within one field it reports the first failure (a malformed GTIN has no meaningful check digit).
- *How do you add a rule?*
  One class in `validation/rules`, one bean in `ValidationConfig`, one code in `ReasonCode` and one row in V3. A test fails if the last two disagree, and the rules download picks the new rule up automatically.

**Flow**

- *Where exactly is Spring Integration used?*
  `IngestionFlowConfig`: a messaging gateway into `ingestChannel`, header enrichment, service activators for each step, a filter with a discard channel, a router on run mode, and an error channel. The folder source uses Spring Integration file filters (`LastModifiedFileListFilter`, `FileSystemPersistentAcceptOnceFileListFilter`) with the JDBC metadata store, so two instances never take the same file.
- *Why not `Files.inboundAdapter` with a poller for the folder?*
  The requirement is nightly by default, with polling optional. A scheduled scan with the same SI filters serves both modes and goes through the same partner lock as S3 and the API. Polling mode is one property.
- *What if the service crashes mid-file?*
  Nothing was promoted (staging). The stale-run job marks the run FAILED after 10 minutes without a heartbeat and releases the lock; `POST /runs/{id}/retry` reprocesses the archived raw file.
- *Large files?*
  Streaming parse in chunks of 1,000, batch inserts of 500, limits of 10 MB and 10,000 rows per file, and an API pull for bigger FULL snapshots.

---

## 6. Review 2 items to keep in mind (not for this call)

Nightly sync, cleanup job and the distributed lock with two instances; partner outage simulation (retries, FAILED run, SQS/SNS alert); versioned APIs, Swagger and Actuator metrics; final end-to-end demo. Two instances can run on ports 8080 and 8081 against the same local MySQL, and the built-in FreshMart API stub simulates the outage with `PARTNER_API_STUB_FAIL_STATUS=503`. These are prepared separately.
