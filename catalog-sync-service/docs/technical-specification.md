# Catalog Sync Service: Technical Specification

Partner product catalog ingestion, validation, loading, audit and alerting on Spring Boot and Spring Integration.

| Item | Detail |
|---|---|
| Version | 1.5 (matches the Word design document v1.5) |
| Author | Yash Maheshwari, Ness Digital Engineering |
| Reviewer | Vipin Ahuja |
| Date | December 2026 |
| Market and stack | India (INR) · Java 21 · Spring Boot 4.2 · Spring Integration 7.2 · MySQL 8.4 |
| Deployment | Laptop without Docker (local MySQL, profile local-fs); AWS target architecture included |

Diagrams are written in Mermaid so they render on GitHub; a PNG of each is in [images/](images/). Focused diagram pages: [High-level architecture](high-level-architecture.md) · [Call flows](call-flow.md) · [ER diagram](er-diagram.md).

## Revision history

| Version | Date | Changes |
|---|---|---|
| 1.0 | 8 Dec 2026 | First complete design. |
| 1.1 | 8 Dec 2026 | Scheduling clarified (partner API, S3 and shared folder on the nightly cron; REST endpoints on demand). Added template and rules download, dry run, resubmission of fixed rejects and supplier run summary. |
| 1.2 | 8 Dec 2026 | Confirmed limits: 50 partners and about 5M products, 5 MB uploads, 10 MB S3/folder files, 10,000 rows per file, run history 12 months, timeouts, retries, rate limits (60 requests a minute per client, 20 dry runs per partner per hour), sizing and performance test plan. |
| 1.3 | 9 Dec 2026 | Full column names (uom renamed to unit_of_measure). |
| 1.4 | 9 Dec 2026 | Review 1 preparation. Date rules (launch_date, discontinue_date; R-DATE-FORMAT, R-DATE-RANGE, R-DATE-ORDER). Currency rule checks ISO 4217 before INR. Validated configuration that fails fast at startup (20.3). Secrets behind one SecretsProvider switch, AWS or LOCAL, with no silent fallback (16.3). Run path without Docker for laptops that cannot install it (20.1.1). Shared-folder files refused as a whole go to error/. |
| 1.5 | 9 Dec 2026 | Supplier run summary lists each rejected row: row number in the file, SKU, GTIN, field, value sent, the reason in plain words with its code, and how to fix it (first 20 rows in the body), with a CSV of every rejected row attached. HTML with a plain-text alternative. Sent only to the partner's own contacts; the SNS/SQS event still carries counts only (12.1). |

## Contents

- [1. Executive summary](#1-executive-summary)
- [2. Context, scope and goals](#2-context-scope-and-goals)
  - [2.1 Problem statement](#21-problem-statement)
  - [2.2 Goals](#22-goals)
  - [2.3 Out of scope (this release)](#23-out-of-scope-this-release)
  - [2.4 Users and what they need](#24-users-and-what-they-need)
- [3. Requirements and traceability](#3-requirements-and-traceability)
- [4. Assumptions and constraints](#4-assumptions-and-constraints)
  - [4.1 Assumptions](#41-assumptions)
  - [4.2 Constraints](#42-constraints)
- [5. Architecture overview](#5-architecture-overview)
  - [5.1 AWS target and local equivalent](#51-aws-target-and-local-equivalent)
  - [5.2 Technology stack](#52-technology-stack)
  - [5.3 Architecture decisions](#53-architecture-decisions)
- [6. Component design](#6-component-design)
- [7. Ingestion design](#7-ingestion-design)
  - [7.1 Channels](#71-channels)
  - [7.2 Common Spring Integration flow](#72-common-spring-integration-flow)
  - [7.3 Canonical file format (one format for every partner)](#73-canonical-file-format-one-format-for-every-partner)
  - [7.4 Partner API source](#74-partner-api-source)
  - [7.5 Nightly run](#75-nightly-run)
  - [7.6 Staging, promotion and upsert](#76-staging-promotion-and-upsert)
- [8. Validation rules and reason codes](#8-validation-rules-and-reason-codes)
  - [8.1 File-level rules](#81-file-level-rules)
  - [8.2 Record-level rules](#82-record-level-rules)
  - [8.3 Duplicate handling](#83-duplicate-handling)
  - [8.4 Reject threshold and quarantine](#84-reject-threshold-and-quarantine)
  - [8.5 Rejected record contents](#85-rejected-record-contents)
  - [8.6 File template and rules download (v1.1)](#86-file-template-and-rules-download-v11)
  - [8.7 Dry run: validate without loading (v1.1)](#87-dry-run-validate-without-loading-v11)
- [9. Run lifecycle and history](#9-run-lifecycle-and-history)
  - [9.1 Idempotency and restart](#91-idempotency-and-restart)
  - [9.2 Resubmitting only the fixed rejects (v1.1)](#92-resubmitting-only-the-fixed-rejects-v11)
- [10. Concurrency and distributed locking](#10-concurrency-and-distributed-locking)
- [11. Reliability and failure handling](#11-reliability-and-failure-handling)
  - [11.1 Retry and backoff](#111-retry-and-backoff)
  - [11.2 Failure modes](#112-failure-modes)
- [12. Notifications and alerting](#12-notifications-and-alerting)
  - [12.1 Supplier run summary (v1.1)](#121-supplier-run-summary-v11)
- [13. Housekeeping, deactivation and retention](#13-housekeeping-deactivation-and-retention)
  - [13.1 Deactivation](#131-deactivation)
  - [13.2 Scheduled jobs](#132-scheduled-jobs)
- [14. Data model](#14-data-model)
  - [14.1 Core DDL](#141-core-ddl)
- [15. API design](#15-api-design)
  - [15.1 Conventions](#151-conventions)
  - [15.2 Endpoints (v1)](#152-endpoints-v1)
  - [15.3 Examples](#153-examples)
- [16. Security](#16-security)
  - [16.1 Authentication](#161-authentication)
  - [16.2 Authorisation](#162-authorisation)
  - [16.3 Secrets management](#163-secrets-management)
  - [16.4 Application and data protection](#164-application-and-data-protection)
- [17. Observability](#17-observability)
- [18. Non-functional requirements and capacity](#18-non-functional-requirements-and-capacity)
  - [18.1 File limits](#181-file-limits)
  - [18.2 Sizing](#182-sizing)
  - [18.3 Scaling path](#183-scaling-path)
  - [18.4 Test data and performance tests](#184-test-data-and-performance-tests)
- [19. Testing strategy](#19-testing-strategy)
- [20. Deployment and configuration](#20-deployment-and-configuration)
  - [20.1 Local environment (laptop, no Docker)](#201-local-environment-laptop-no-docker)
  - [20.2 AWS target deployment](#202-aws-target-deployment)
  - [20.3 Configuration](#203-configuration)
  - [20.4 Repository layout](#204-repository-layout)
- [21. Risks and mitigations](#21-risks-and-mitigations)
- [22. Future scope](#22-future-scope)
- [23. Delivery plan](#23-delivery-plan)
- [Appendix A. Glossary](#appendix-a-glossary)
- [Appendix B. Sample input and rejects](#appendix-b-sample-input-and-rejects)
- [Appendix C. GTIN check digit](#appendix-c-gtin-check-digit)

# 1. Executive summary

Partners send product catalog data to the company through four routes: a paginated partner REST API, CSV files dropped into Amazon S3, files uploaded through our REST API, and files placed in a shared folder. The data is often wrong. GTINs fail their check digit, prices are negative or above MRP, mandatory fields are missing, rows repeat inside a file and the same file is sent twice.

This document is the final design for the **Catalog Sync Service**, a Spring Boot 4 service that takes catalog data from all four routes through **one Spring Integration flow**, applies **one set of validation rules**, loads only valid products into MySQL, keeps every rejected row with a clear reason, and records every execution. It runs on a nightly schedule (partner API, S3 and shared folder) and on demand through our REST endpoints (upload and manual trigger). Overlapping runs are prevented by a database-backed distributed lock, transient failures are retried with backoff, and failed runs raise alerts.

The design answers a question that suppliers will ask: **"I sent this data. Why was my product not updated?"** Every file we receive is archived unchanged, every run has a history record, and every rejected row is kept with its row number, its original content and a reason code that says what the partner must fix. A supplier, or an operator on their behalf, can look up a run and download its rejects as a CSV.

Version 1.1 adds four features for suppliers: a **downloadable file template and rules**, a **dry run** that validates a file without loading it, **resubmission of only the fixed rejects**, and a **run summary email after every run**. Together they turn the reject report from an error log into a fix-and-resend loop that suppliers can run themselves.

### Key design decisions

- **One flow, many channels.** Channel adapters only discover input. Everything after that point (file checks, archiving, parsing, validation, staging, promotion, audit) is shared code, so the rules cannot drift between channels.
- **Validate everything first, then promote.** Records are written to a staging table and promoted only after the whole input is validated. A file with too many errors is **quarantined** rather than half loaded, and a failed run never leaves a partial catalog.
- **Upsert on change only.** Each record carries a SHA-256 content hash. Unchanged products are not rewritten. Changed products are updated and their price change is kept in a price history table (the ₹1,000 → ₹900 case).
- **Safe deactivation.** Products missing from a partner's full feed are marked inactive, never deleted on the spot, and a guard stops a truncated file from deactivating a large part of the catalog. A cleanup job purges them after the retention period.
- **Multi-instance ready.** The service is stateless. ShedLock on MySQL gives one lock per partner, shared by scheduled and manual runs. A second trigger gets HTTP 409 with the id of the active run.
- **AWS target, local equivalent.** The design targets AWS (S3, SNS/SQS, Secrets Manager, SES, RDS, Cognito) and runs today on a laptop without Docker: a local MySQL, the filesystem, an in-process publisher, environment-variable secrets and log email delivery. All cloud access sits behind ports, so switching between AWS and local is a configuration change.
- **Supplier self-service.** Suppliers can download the template, test a file with a dry run, fix only the rejected rows and send them back linked to the original run, and get a summary of every run by email.
- **No plain-text secrets.** Database credentials and partner API keys come from Secrets Manager on AWS, or from environment variables on the laptop. Our own API keys are stored only as hashes.

# 2. Context, scope and goals

## 2.1 Problem statement

The company keeps a product catalog for one market, India, that is fed by partner data. Today that data arrives in different shapes and with different quality, and nothing stops bad data from reaching the catalog. When a product does not update, nobody can show the partner which row failed and why.

## 2.2 Goals

1. Ingest catalog data from the partner REST API, S3 and a shared folder on a nightly schedule, and from REST uploads and manual triggers on demand.
2. Apply the same validation rules to every channel, and load only valid records.
3. Insert new products and update changed ones (upsert), without touching unchanged products.
4. Store every rejected record with reason codes, and keep the original file, so any supplier question can be answered.
5. Track every execution in a run history, with counts, timings, trigger and outcome.
6. Prevent overlapping runs across instances and between scheduled and manual triggers.
7. Recover safely from transient failures and alert people when a run fails or needs review.
8. Deactivate products that partners stop sending, and purge old rejects and inactive products.
9. Expose versioned, secured REST APIs with Swagger documentation and Actuator metrics.
10. Let suppliers fix their own data: template download, dry run, resubmission of fixed rejects and a run summary after every run.

## 2.3 Out of scope (this release)

- Multiple countries, GLN or target-market modelling. One market (India, INR) is in scope, as agreed.
- A web user interface. The REST APIs and Swagger UI are the interface.
- CI/CD pipelines and cloud provisioning. The laptop run is the delivery target; the AWS deployment is designed (and scripted for a test account) but not provisioned for production.
- Product enrichment (images, digital assets, attribute taxonomies) and syndication to retailers.

## 2.4 Users and what they need

**Table 1. Personas**

| Persona | Who | What they need from the service |
|---|---|---|
| Partner / supplier | A partner's catalog team or system | Download the template and rules, test a file with a dry run, send a file in any supported way, get a summary of every run, and resend only the fixed rows. |
| Operator | Our catalog operations team | Trigger a run, watch progress, search products and rejects, answer "why wasn't my data updated?", retry a failed run. |
| Admin | Platform owner | Configure partners and thresholds, approve or discard quarantined runs, manage API clients. |
| Viewer | Business users, support | Read-only search of products, runs and rejects. |
| On-call engineer | Support / SRE | Alerts with context, health and metrics, structured logs searchable by run id. |

**Figure 1. System context**

```mermaid
flowchart LR
  papi(["Partner system<br/>REST catalog API"])
  sup(["Partner / supplier<br/>file drop, upload"])
  ops(["Operator / Admin"])
  svc["<b>Catalog Sync Service</b><br/>Spring Boot 4 · Spring Integration 7<br/>validates, loads, audits"]
  db[("Catalog DB<br/>MySQL 8.4")]
  s3[/"Object storage<br/>S3: inbound, raw archive"/]
  fld[/"Shared folder<br/>inbound drop zone"/]
  alerts{{"Alerts<br/>SNS topic → SQS"}}
  mail["Email<br/>SMTP: SES (AWS) / data/mail (laptop)"]
  sec["Secrets<br/>Secrets Manager / env vars"]
  idp["Identity provider<br/>Cognito / built-in token endpoint"]
  mon["Monitoring<br/>CloudWatch / Prometheus"]
  papi -->|"nightly pull (paginated)"| svc
  sup -->|CSV drop| s3
  sup -->|CSV drop| fld
  sup -->|"upload · dry run · resubmit (API key)"| svc
  ops -->|"search, runs, rejects, trigger (JWT)"| svc
  svc -->|"nightly list / read / archive"| s3
  svc -->|nightly scan| fld
  svc -->|upsert, audit| db
  svc -->|"failures + run summaries"| alerts
  alerts --> mail
  svc -.->|startup| sec
  svc -.->|JWKS| idp
  mon -.->|/actuator/prometheus| svc
```

<sub>Rendered image: [images/01-context.png](images/01-context.png)</sub>

# 3. Requirements and traceability

The table maps each requirement from the use case, and each point clarified in the requirement call, to the part of this document that meets it.

**Table 2. Requirement traceability**

| ID | Requirement | How the design meets it | Section |
|---|---|---|---|
| R1 | Nightly jobs pull from a paginated REST API and from CSV files in S3 (and the shared folder) | Cron 02:00 IST per partner; API client, S3 source and folder scanner feed the common flow | 7.1, 7.4 |
| R2 | On-demand processing via REST, all through one Spring Integration flow (clarified: REST is on demand, folder is scheduled) | Upload gateway and manual trigger publish to the same ingestChannel as the scheduled sources | 7.1, 7.2 |
| R3 | Same validation rules on every channel | One validation engine after the channel adapters; file and record rule catalogue | 8 |
| R4 | Valid products upserted into MySQL | Staging then hash-based upsert; price history | 7.6 |
| R5 | Rejected records stored with reason codes; full audit, including invalid files | rejected_record with original row and reasons; raw file archive; REJECTED_FILE runs | 8, 9 |
| R6 | Every execution tracked in run history | sync_run table and run state machine; run APIs | 9 |
| R7 | Distributed lock prevents overlapping scheduled and manual runs | ShedLock per partner; 409 RUN_IN_PROGRESS | 10 |
| R8 | Retry and backoff for transient failures; alerts via SQS/SNS for failed runs | Retry policies per dependency; transactional outbox → SNS → SQS → email | 11, 12 |
| R9 | Cleanup removes old rejects and deactivates products no longer received | Deactivation on full feeds with guard; scheduled cleanup and purge | 13 |
| R10 | Secrets in AWS Secrets Manager (or a legitimate alternative) | SecretsProvider abstraction: AWS Secrets Manager or LOCAL (environment variables); ECS injects DB and SMTP secrets; never plain text | 16.3 |
| R11 | Versioned REST APIs: product search, run history, rejects, manual trigger, Swagger, Actuator | /api/v1 endpoints, springdoc OpenAPI, Actuator + Micrometer | 15, 17 |
| R12 | Single country; production grade, not a prototype; unit tests expected | India/INR rules; NFRs; test strategy on a real local MySQL and coverage gates | 4, 18, 19 |
| R13 | File size limits and scaling defined by the developer, with test data | Limits per channel; sizing; data generator and performance tests | 18 |
| R14 | Discontinued products marked inactive, then purged later | DISCONTINUED status from feed; NOT_IN_FEED deactivation; purge after retention | 13 |
| R15 | Notifications by email or another channel | NotificationPublisher: SNS/SQS events plus SMTP email | 12 |
| R16 | Downloadable file template and rules (v1.1) | Template CSV and rules JSON generated from the rule catalogue; partner-specific headers | 8.6 |
| R17 | Validate without loading: dry run (v1.1) | mode=validate on the upload endpoint; VALIDATE_ONLY run with full reject report | 8.7 |
| R18 | Resubmit only the fixed rejects (v1.1) | reject_ref column in the export; RESUBMIT run linked by parent_run_id; rejects marked resolved | 9.2 |
| R19 | Run summary for the supplier, not only failure alerts (v1.1) | RUN_SUMMARY event after every run to partner contacts through the outbox and notifier | 12.1 |

# 4. Assumptions and constraints

## 4.1 Assumptions

- **Market.** One market, India. Prices are in INR, include all taxes, and the selling price may not exceed MRP (Legal Metrology rules on packaged goods). GST rate and HSN code are optional attributes.
- **Product identity.** A product is identified by GTIN within a partner. The same GTIN from two partners is two partner offers of one product, so the unique key is (partner, GTIN). Partner SKU is also unique within a partner.
- **Feed types.** Each partner is configured as FULL (every file or API run is the complete catalog) or PARTIAL (only changes). Products are deactivated for missing from the feed only for FULL feeds.
- **Formats.** Files are UTF-8 CSV with a header row, comma separated, RFC 4180 quoting. Every partner and every channel uses the one canonical template (section 7.3); there is no per-partner column mapping. The partner API returns JSON pages whose field names are the template column names.
- **Volumes (confirmed).** Up to 50 partners and about 5 million active products in total (about 100,000 per partner on average). Files are at most 10,000 rows: 5 MB for REST uploads and 10 MB for S3 and folder files. The partner API has no row limit, because it is paged. These numbers drive the limits in section 18 and are tested with generated data.
- **Full snapshots larger than one file.** A partner whose catalog is bigger than 10,000 rows sends its full snapshot through the partner API, or sends PARTIAL files with explicit DISCONTINUED rows. Deactivation for missing products only applies to complete snapshots (section 13.1); multi-part file sets are future scope.
- **Partner API.** Partners expose page-number or cursor pagination with an API key or bearer token. A built-in stub (`/stub/partners/{code}/products`, profile local-fs) stands in for a real partner during development.
- **Environment.** The company laptop cannot run Docker and there is no production AWS account in this phase, so the service runs as a plain Java process on the laptop. The architecture still shows the AWS target, because that is how it would go to production.

## 4.2 Constraints

- Java 21 (LTS), Spring Boot 4.2, Spring Integration 7.2, MySQL 8.4 LTS, Maven. Exact versions are pinned through the Spring Boot BOM when the code starts.
- The service must run on a laptop without Docker (Java 21 and a local MySQL only), with no cloud account and no secrets in the repository.
- Design is reviewed once and must be final. Open choices are decided here, with the reasons, rather than left as options.

# 5. Architecture overview

The service is a single deployable Spring Boot application built in a ports-and-adapters (hexagonal) style. Inbound adapters (REST controllers and the scheduler) start work. The application layer orchestrates runs. The domain layer holds the validation rules and has no framework code. Outbound adapters talk to MySQL, object storage, messaging, email and the secrets store through interfaces, which is what lets the same code run on AWS and on a laptop.

**Figure 2. High-level architecture (AWS target and local equivalent)**

```mermaid
flowchart TB
  subgraph IN["1 · Ingestion channels"]
    direction LR
    sch["Nightly scheduler<br/>02:00 IST · ShedLock"]
    s3in["S3 source<br/>list + stream"]
    apiin["Partner API source<br/>paginated · retry"]
    fin["Folder scanner<br/>nightly · polling optional"]
    up["Upload API (on demand)<br/>load · dry run · resubmit"]
    man["Manual trigger<br/>(on demand)"]
    sch --> s3in & apiin & fin
  end
  subgraph CORE["2 · Catalog Sync Service (Spring Boot 4, stateless, N instances)"]
    orch["Run orchestrator<br/>per-partner lock · run history · state machine"]
    flow["Common Spring Integration flow<br/>file guard (template header) → archive → parse → validate → stage"]
    val["Validation engine<br/>file + record rules · reason codes"]
    promo["Promotion service<br/>threshold · upsert changed only · deactivation guard"]
    outbox["Transactional outbox<br/>alerts + supplier run summaries"]
    qapi["Query & admin APIs v1<br/>products · runs · rejects · templates"]
    hk["Housekeeping jobs<br/>cleanup · purge · stale-run recovery"]
    orch -->|CatalogBatch| flow
    flow --> val
    flow -->|end of input| promo
    orch -->|run events| outbox
  end
  subgraph PLAT["3 · Platform services: AWS target / local equivalent"]
    db[("Relational DB<br/>RDS MySQL 8.4 / mysql:8.4")]
    s3[/"Object storage<br/>Amazon S3 / filesystem"/]
    msg{{"Messaging<br/>SNS → SQS + DLQ / in-process"}}
    mail["Email<br/>Amazon SES / data/mail"]
    sec["Secrets<br/>Secrets Manager / env vars"]
    idp["Identity<br/>Cognito / built-in token endpoint"]
    msg --> mail
  end
  s3in & apiin & fin & up & man --> orch
  flow -->|archive raw file| s3
  promo -->|JDBC batch| db
  hk --> db
  qapi --> db
  outbox -->|publish| msg
  qapi -.->|JWKS| idp
  orch -.->|startup config| sec
```

<sub>Rendered image: [images/02-architecture.png](images/02-architecture.png)</sub>

## 5.1 AWS target and local equivalent

Each platform service has an AWS target and a local equivalent that runs on the laptop without Docker. The application chooses between them by Spring profile (`aws` or `local-fs`) and configuration only. No code changes.

**Table 3. Platform mapping**

| Capability | AWS target (production) | Local equivalent (laptop, profile local-fs, no Docker) |
|---|---|---|
| Relational database | Amazon RDS for MySQL 8.4, Multi-AZ | MySQL installed on the laptop |
| Object storage | Amazon S3 (SSE-KMS, lifecycle rules) | Filesystem adapter (`data/storage`) |
| Alert and summary events | Amazon SNS → SQS + DLQ | In-process publisher |
| Secrets | AWS Secrets Manager (rotation) | Configuration / environment variables (LOCAL secrets provider) |
| Email | Amazon SES (SMTP) | Log delivery: emails written to `data/mail` |
| Identity (JWT issuer) | Amazon Cognito | Built-in token endpoint (`POST /api/v1/auth/token`, HS256) |
| Partner API | The partner's real API | Built-in stub (`/stub/partners/{code}/products`) |
| Shared folder | Amazon EFS (or AWS Transfer Family into S3) | `data/inbound/<PARTNER>` |
| Compute | ECS Fargate, 2+ tasks behind an ALB | `java -jar` (two instances on ports 8080 and 8081 for the lock demo) |
| Monitoring | CloudWatch | Actuator metrics (`/actuator/prometheus`) |

> **No Docker locally.** The company laptop cannot run Docker, so the local equivalent is a plain Java process with the `local-fs` profile: every AWS service sits behind a port (ObjectStorage, NotificationPublisher, SecretsProvider, mail delivery), and the profile picks the local adapter with no code change. The `aws-dev` profile runs the same laptop app against a real AWS account.

## 5.2 Technology stack

**Table 4. Technology choices**

| Concern | Choice | Why |
|---|---|---|
| Language / runtime | Java 21 LTS, Spring Boot 4.2 | Current supported Boot line; virtual threads for I/O-heavy work; team skill set |
| Integration | Spring Integration 7.2 (Java DSL) | Required by the use case; channel adapters, splitter, router and error channel give one flow for all channels |
| Scheduling and locking | Spring @Scheduled + ShedLock (JDBC provider) | Lightweight; the lock lives in the database we already run; works across instances |
| Boilerplate reduction | Lombok (compile time only) | @Getter/@Setter on entities, @RequiredArgsConstructor, @Slf4j; no @Data on entities; DTOs stay records |
| Persistence | Spring Data JPA for reads and admin; JdbcTemplate batch for bulk writes | JPA is productive for queries; plain JDBC batches are many times faster for upserting large files |
| Migrations | Flyway | Versioned, repeatable schema; seeds reason codes |
| CSV parsing | FastCSV | Streaming, RFC 4180 compliant, very low allocation |
| HTTP client | Spring RestClient (JDK HttpClient) | Built into Spring Framework 7; timeouts and interceptors |
| Retry | Spring Framework 7 core retry (@Retryable, RetryTemplate) | Now part of the framework itself; exponential backoff with jitter |
| AWS access | AWS SDK v2 (S3, SNS, SQS, Secrets Manager clients) | Small, explicit dependency; used only by the aws and aws-dev profiles |
| Security | Spring Security 7: OAuth2 resource server (JWT) + API-key filter | Standard JWT validation via JWKS; machine clients use API keys |
| API docs | springdoc-openapi (Boot 4 line) | OpenAPI 3.1 and Swagger UI generated from code |
| Observability | Actuator, Micrometer (Prometheus registry), structured JSON logs | Health probes, metrics and log fields for every run |
| Testing | JUnit 5, Mockito, AssertJ, ArchUnit, JaCoCo; end-to-end tests on a locally installed MySQL | Real database in tests without Docker; architecture rules enforced |
| Packaging | Executable jar locally; Docker image (layered jar, temurin base) only for the AWS deployment | Runs on a laptop without Docker |

## 5.3 Architecture decisions

**Table 5. Key decisions and alternatives considered**

| Decision | Alternatives considered | Reason for the choice |
|---|---|---|
| Stage the whole input, then promote | Write valid rows directly while streaming | Allows the reject-threshold quarantine and the deactivation guard before any product changes; failed runs leave no partial load; staging makes restart idempotent |
| One lock per partner (ShedLock) | One global lock; Spring Integration JdbcLockRegistry; Redis | Different partners can run in parallel; same partner never overlaps; no new infrastructure |
| Hash-based change detection | Always update every row | Accurate inserted/updated/unchanged counts, far fewer writes, a clean price history |
| Transactional outbox for alerts | Publish to SNS directly from the run | An alert is never lost if SNS is down, and never sent for a transaction that rolled back |
| SNS → SQS → email notifier | Send email directly; SNS email subscriptions | Decouples alert delivery from runs; SQS gives retries and a DLQ; other systems can subscribe to the same topic later |
| Spring Batch not used | Spring Batch chunk jobs | The use case asks for Spring Integration; staging and run history give the restartability Batch would add. Kept as a scaling option (section 22) |
| Modular monolith | Separate ingestion and API microservices | One team, one database, modest volume; module boundaries (enforced by ArchUnit) keep a later split cheap |

# 6. Component design

**Figure 3. Modules and dependencies**

```mermaid
flowchart TB
  api["<b>api</b> · inbound web adapters<br/>Product/Run/Ingestion/Reject/Partner controllers<br/>GlobalExceptionHandler (RFC 9457)"]
  integ["<b>integration</b> · Spring Integration<br/>IngestionFlowConfig · S3SourceAdapter · PartnerApiClient<br/>FolderInboundConfig · CsvRecordParser · CanonicalFormat"]
  app["<b>application</b> · use cases<br/>RunOrchestrator · IngestionService · PromotionService<br/>QuarantineService · HousekeepingService · ProductQueryService<br/>ports: ObjectStorage · Notification · Lock · ProductWrite"]
  dom["<b>domain</b> · pure Java<br/>CanonicalProduct · RuleEngine · GtinValidator<br/>ReasonCode · RunStatus · RecordHasher"]
  infra["<b>infrastructure</b> · outbound adapters<br/>JdbcProductUpsertRepository · JPA repositories<br/>S3 / SNS / SMTP adapters · OutboxRelay · ShedLock"]
  cfg["<b>config / security</b><br/>SecurityConfig · SchedulingConfig · OpenApiConfig"]
  api --> app
  integ --> app
  app --> dom
  infra -.->|implements ports| app
  infra -.-> dom
```

<sub>Rendered image: [images/04-components.png](images/04-components.png)</sub>

**Table 6. Module responsibilities**

| Module | Responsibility | Main classes |
|---|---|---|
| api | REST endpoints, request validation, DTO mapping, error responses (RFC 9457 Problem Details) | ProductController, RunController, IngestionController, RejectController, PartnerController |
| integration | Spring Integration flow, channel adapters, parsing and the canonical format check | IngestionFlowConfig, S3SourceAdapter, PartnerApiClient, FolderInboundConfig, CsvRecordParser, CanonicalFormat |
| application | Use cases and transactions: start and finish runs, promote, quarantine, housekeeping; defines ports | RunOrchestrator, IngestionService, PromotionService, QuarantineService, HousekeepingService |
| domain | Canonical product, validation rules, reason codes, run state machine; pure Java | CanonicalProduct, RuleEngine, GtinValidator, ReasonCode, RunStatus, RecordHasher |
| infrastructure | Adapters for MySQL, S3, SNS/SQS, SMTP, ShedLock, secrets; outbox relay | JdbcProductUpsertRepository, S3ObjectStorageAdapter, SnsNotificationAdapter, SmtpEmailAdapter, OutboxRelay |
| config / security | Security chain, scheduling, OpenAPI, observability wiring | SecurityConfig, SchedulingConfig, OpenApiConfig |

Validation rules implement a small `ValidationRule` interface and are discovered as Spring beans, so a new rule is one class plus a reason code row, with no change to the flow. Rules are ordered and grouped (structure, mandatory, format, business), and a record collects every failure, not only the first, so a partner can fix all problems in one pass.

# 7. Ingestion design

## 7.1 Channels

**Table 7. Ingestion channels**

| Channel | Trigger | How input is found | Duplicate protection | Raw archive |
|---|---|---|---|---|
| Partner REST API | Nightly cron 02:00 IST; manual trigger | Page through GET /products (page or cursor), 500 items per page, until an empty page or no next cursor; max-pages guard | Not needed: unchanged records are skipped by hash | Pages saved as NDJSON in raw/ |
| Amazon S3 | Nightly cron 02:00 IST; manual trigger | List inbound/{partner}/ for *.csv not yet processed (S3 key + ETag in metadata store) | SHA-256 of file content per partner | Copied to raw/, source moved to processed/ or error/ |
| REST upload | On demand: POST /api/v1/ingestions/uploads | Multipart file streamed to a temp file while hashing | SHA-256 → 409 DUPLICATE_FILE | Stored in raw/ |
| Shared folder | Nightly cron 02:00 IST; manual trigger. Optional polling mode (every 30 s) by configuration | Scan inbound/{partner}/*.csv; ignores *.tmp and hidden files; file must be stable for 10 s | Accept-once filter in JDBC metadata store + SHA-256 | Copied to raw/, moved to processed/ (rows read, even with rejects or a quarantine) or error/ (whole file refused, such as F-HEADER, or the run failed) |
| Manual trigger | On demand: POST /api/v1/runs | Runs the partner's configured source (API, S3 or folder) immediately | Same as that source | Same as that source |
| Dry run (v1.1) | On demand: POST …/uploads?mode=validate | Same as REST upload | Not recorded as processed, so the same file can be loaded later | Stored in raw/ |

> **Scheduling (clarified with Vipin).** Scheduled channels are the partner REST API pull, S3 and the shared folder, all run by the nightly cron at 02:00 IST through the same scheduler and per-partner lock. Our REST endpoints (upload, dry run and manual trigger) are the on-demand path. For partners who need faster turnaround, the folder channel can be switched to polling every 30 seconds with `catalog-sync.folder.mode=POLLING`; the default is `SCHEDULED`.

Partners writing to the shared folder or S3 must write the file under a temporary name and rename it when complete (or upload with a single S3 PUT). The folder scanner also skips any file whose size changed in the last 10 seconds. This prevents half-written files from being picked up.

## 7.2 Common Spring Integration flow

All channel adapters produce a `CatalogBatch` message (partner, source, trigger, a handle to the input stream, file name and size) and send it to `ingestChannel`. From there every input follows the same path.

**Figure 4. Common Spring Integration flow**

```mermaid
flowchart TB
  a1["S3 source"] & a2["Partner API source"] & a3["Folder scanner"] & a4["Upload gateway<br/>load · validate · resubmit"] & a5["Manual trigger"] --> ch(["ingestChannel"])
  ch --> enrich["Header enricher<br/>runId · partner · source · trigger · correlationId"]
  enrich --> lock["Run orchestrator<br/>lock catalog-sync:{partner} → sync_run IN_PROGRESS<br/>busy → 409 / skip · dry run: no lock"]
  lock --> guard["File guard<br/>type · size · encoding · header · SHA-256 duplicate"]
  guard -->|pass| arch["Archive raw input<br/>raw/{partner}/{date}/{runId}_{file}"]
  guard -.->|"fail: REJECTED_FILE / SKIPPED_DUPLICATE"| fin
  arch --> parse["Streaming parser<br/>CSV / JSON pages → RawRecord"]
  parse --> chunk["Chunker<br/>1,000 records per message"]
  parse -.->|any exception| err["errorChannel<br/>transient → retry · permanent → FAILED + alert"]
  chunk --> map["Canonical record (no mapping) → CanonicalProduct"]
  map --> val["Record validator<br/>all rules → ValidationResult"]
  val --> route{"valid?"}
  route -->|yes| stage["Staging writer<br/>staging_record (dup check by unique key)"]
  route -->|no| rej["Reject writer<br/>rejected_record (raw row + reasons)"]
  stage & rej --> eoi["End of input · counts"]
  eoi --> dry{"dry run?"}
  dry -->|yes| validated["VALIDATED<br/>report only"]
  dry -->|no| thr{"reject ratio<br/>≤ threshold?"}
  thr -->|yes| promo["Promotion<br/>upsert changed rows · price history · deactivation"]
  thr -->|no| quar["QUARANTINED<br/>admin approves / discards"]
  promo & quar & validated --> fin["Finalise run<br/>status · counts · unlock · outbox events"]
```

<sub>Rendered image: [images/03-si-flow.png](images/03-si-flow.png)</sub>

**Table 8. Flow steps**

| Step | What happens | Spring Integration element |
|---|---|---|
| 1. Enrich | Adds runId, partnerCode, sourceType, triggerType and correlationId headers; puts them into the logging MDC | enrichHeaders |
| 2. Lock and open run | Acquires catalog-sync:{partner}; inserts sync_run as IN_PROGRESS. If the lock is busy: 409 for API callers, skip and log for scheduled runs | service activator (RunOrchestrator) |
| 3. File guard | File-level rules (section 8.1). Failure ends the run as REJECTED_FILE or SKIPPED_DUPLICATE, with the reason recorded | filter with discard channel |
| 4. Archive | Stores the untouched input at raw/{partner}/{yyyy}/{MM}/{dd}/{runId}_{file} | service activator (ObjectStoragePort) |
| 5. Parse | Streams rows; never loads a whole file into memory | splitter (streaming iterator) |
| 6. Chunk | Groups 1,000 rows per message; a bounded queue applies back-pressure | aggregator with release strategy |
| 7. Read | Reads each row as canonical fields (no conversion); trims, parses decimals (the GTIN is stored exactly as sent) | transformer (CanonicalFormat) |
| 8. Validate | Runs record rules; collects all failures per record | service activator (RuleEngine) |
| 9. Route and write | Valid records → staging_record; invalid → rejected_record. Both in JDBC batches | router + two outbound handlers |
| 10. Complete | An end-of-input marker triggers the threshold check, promotion or quarantine, and run finalisation. A dry run (mode VALIDATE_ONLY) stops here with status VALIDATED and never promotes | service activator (PromotionService) |
| Errors | Any exception goes to the error channel, which classifies it as transient or permanent, retries or fails the run, and writes an outbox alert | errorChannel |

## 7.3 Canonical file format (one format for every partner)

The canonical CSV (`GET /api/v1/templates/catalog.csv`) is the only file contract, for every partner and every channel (upload, shared folder, S3 and partner API). There is no per-partner column mapping and no value conversion: partners send data in this template, and the service validates it as received.

- **Header (CSV):** every column of Table 9, spelled exactly as shown (lower case), once each, in any order. Optional columns must be present and may be left blank. `reject_ref` is the only extra column allowed (resubmitted fixed rows). A missing, unknown, misspelt or repeated column rejects the whole file with F-HEADER.
- **Partner API:** each JSON item uses the same field names. An unknown field rejects the run with F-HEADER; a field left out of an item counts as blank, so the row rules decide (R-REQUIRED for required fields).
- **Values:** decimals use a point (`1299.00`), dates `yyyy-MM-dd`. Anything else is rejected by the row rules with its reason code; nothing is converted.

**Table 9. Canonical CSV columns**

| Column | Required | Type and format | Example |
|---|---|---|---|
| gtin | Yes | Exactly 12 digits (0-9) with a valid GS1 check digit; unique per partner | 901234567898 |
| partner_sku | Yes | Up to 64 characters: letters, digits, - _ . | AMB-TV-55-X1 |
| product_name | Yes | 3 to 255 characters | Ambient 55" 4K Smart TV |
| brand | Yes | Up to 100 characters | Ambient |
| category | Yes | Category code from the configured list | ELEC-TV |
| description | No | Up to 4,000 characters | … |
| mrp | Yes | Decimal, 2 places, > 0, ≤ 1,00,00,000 | 54999.00 |
| price | Yes | Decimal, 2 places, > 0 and ≤ mrp | 48999.00 |
| currency | No | INR only (default INR) | INR |
| gst_rate | No | Percentage from the configured list of GST rates | 18 |
| hsn_code | No | 4, 6 or 8 digits | 852872 |
| unit_of_measure / net_quantity | No | Unit (EA, KG, G, L, ML, PACK) and positive number | EA / 1 |
| image_url | No | Absolute https URL, up to 1,000 characters | https://…/tv.jpg |
| status | No | ACTIVE or DISCONTINUED (default ACTIVE) | ACTIVE |
| launch_date | No | Date yyyy-MM-dd, from 2000-01-01 up to one year ahead (v1.4) | 2026-04-01 |
| discontinue_date | No | Date yyyy-MM-dd, on or after launch_date (v1.4) | 2027-03-31 |

## 7.4 Partner API source

- Configured per partner: base URL, pagination style (page number or cursor), page size (default 500), auth type and the name of the secret that holds the credential.
- Requests use a 5-second connect timeout and a 30-second read timeout. Transient failures (timeouts, connection resets, HTTP 429, 502, 503, 504) are retried with exponential backoff and jitter; a 429 `Retry-After` header is honoured. Other 4xx errors are permanent and fail the run at once.
- A max-pages guard (default 10,000) stops a broken cursor from looping forever.
- Each item must use the template field names (section 7.3) and is validated exactly like a file row. Pages are archived as NDJSON so an API run can be audited like a file.
- If the API fails midway, nothing is promoted (the staging table holds the pages so far, and is discarded), and the run fails with an alert. The next attempt starts again from page one.

## 7.5 Nightly run

**Figure 5. Nightly scheduled run (API or S3)**

```mermaid
sequenceDiagram
  autonumber
  participant S as Scheduler (@Scheduled + ShedLock)
  participant O as RunOrchestrator
  participant DB as MySQL
  participant SRC as Partner API / S3 / folder
  participant F as Ingestion flow
  participant V as ValidationEngine
  participant P as PromotionService
  participant OB as Outbox relay
  S->>O: nightlySync() 02:00 IST, each enabled partner
  O->>DB: acquire lock catalog-sync:{partner}
  alt lock held by another run
    O-->>S: skip partner, log + metric
  else lock acquired
    O->>DB: INSERT sync_run (IN_PROGRESS, SCHEDULED)
    loop each page / new file
      O->>SRC: GET page n or read object (stream)
      Note right of SRC: timeouts, 5xx, 429 retried with backoff + jitter
      SRC-->>O: page / byte stream
      O->>F: send CatalogBatch
      F->>F: archive raw, parse (template columns)
      F->>V: validate(chunk)
      V-->>F: valid + rejected (reason codes)
      F->>DB: batch insert staging_record / rejected_record
      O->>DB: UPDATE sync_run.heartbeat_at
    end
    O->>P: promote(runId)
    alt reject ratio within threshold
      P->>DB: insert new, update changed (hash), touch unchanged
      P->>DB: price history, deactivate unseen (FULL feed, guard)
      P-->>O: counts
    else above threshold
      P-->>O: QUARANTINED (nothing promoted)
    end
    O->>DB: final status + outbox events (same TX)
    O->>DB: release lock
  end
  OB->>DB: poll PENDING events (every 10 s)
  OB->>OB: publish to SNS: alerts + RUN_SUMMARY
```

<sub>Rendered image: [images/05-seq-nightly.png](images/05-seq-nightly.png)</sub>

## 7.6 Staging, promotion and upsert

Promotion runs only when the whole input has been validated and the reject ratio is within the partner's threshold. It works in chunks of 500 staged records, in its own transaction per chunk:

1. Load existing products for the chunk's GTINs: `SELECT id, gtin, record_hash, mrp, price, status FROM product WHERE partner_id = ? AND gtin IN (…)`.
2. Classify each record as **new** (no row), **changed** (hash differs, or the product was inactive) or **unchanged** (same hash).
3. Batch insert new products; batch update changed products and write a `product_price_history` row when mrp or price changed; batch update `last_seen_run_id` for unchanged products.
4. After the last chunk, for FULL feeds only, deactivate products of this partner that were not seen in this run (section 13).

Because each record is compared by hash, running promotion twice gives the same result. That makes chunk-level commits safe: if an instance dies halfway, a retry re-promotes from staging and only the remaining work changes anything. The partner lock guarantees that no other run writes the same partner's products in the meantime.

The record hash is SHA-256 over the canonical fields in a fixed order (after normalisation), so formatting differences such as trailing spaces or "48999" against "48999.00" do not count as changes.

```sql
-- New products (insert), protected by the unique key as a safety net
INSERT INTO product (partner_id, gtin, partner_sku, name, brand, category, mrp, price,
                     currency, gst_rate, hsn_code, status, record_hash,
                     first_seen_run_id, last_seen_run_id, last_changed_run_id)
VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'INR', ?, ?, 'ACTIVE', ?, ?, ?, ?) AS new
ON DUPLICATE KEY UPDATE last_seen_run_id = new.last_seen_run_id;

-- Changed products (update with optimistic version check)
UPDATE product SET name = ?, brand = ?, category = ?, mrp = ?, price = ?, gst_rate = ?,
       hsn_code = ?, status = ?, inactive_reason = NULL, deactivated_at = NULL,
       record_hash = ?, last_seen_run_id = ?, last_changed_run_id = ?, version = version + 1
WHERE id = ? AND version = ?;
```

# 8. Validation rules and reason codes

There is no functional specification for the data rules, so this section defines them. Rules run in two levels. File-level rules decide whether an input is processed at all. Record-level rules decide whether each row is loaded. Every rule has a stable reason code, a message for the partner and the action the partner should take. The codes are seeded by Flyway into the `reason_code` table and returned by `GET /api/v1/reason-codes`.

## 8.1 File-level rules

**Table 10. File-level rules (run outcome in brackets)**

| Code | Rule | Partner action |
|---|---|---|
| F-EMPTY | File has no data rows [REJECTED_FILE] | Send a file with at least one product row |
| F-TYPE | Extension is not .csv, or content is not text (zip, Excel, binary) [upload: 400, no run; S3/folder: REJECTED_FILE] | Export as UTF-8 CSV |
| F-SIZE | File larger than the channel limit (5 MB upload, 10 MB S3/folder) [upload: 400, no run; S3/folder: REJECTED_FILE] | Split the file |
| F-ROWS | More than 10,000 data rows [REJECTED_FILE] | Split the file, or use the partner API for large full snapshots |
| F-ENCODING | Not valid UTF-8 (a UTF-8 BOM is accepted) [REJECTED_FILE] | Save as UTF-8 |
| F-HEADER | Header is not the catalog template: a template column is missing, a column is not in the template (names must match exactly), or a column appears twice; for the partner API, an item field that is not in the template [REJECTED_FILE] | Download the template (GET /api/v1/templates/catalog.csv) and use its header row exactly |
| F-DUPLICATE | Same SHA-256 content already processed for this partner [SKIPPED_DUPLICATE, HTTP 409 for uploads] | None, or send the corrected file |
| F-PARTNER | Unknown or disabled partner code, or folder/prefix not mapped to a partner [REJECTED_FILE] | Contact operations |
| F-THRESHOLD | Rejected rows exceed the partner threshold (default 25%) [QUARANTINED] | Review the rejects; an admin approves or discards |
| F-DEACT-GUARD | A FULL feed would deactivate more than the guard (default 20%) of active products [QUARANTINED] | Confirm whether the file is complete |
| F-SOURCE-UNAVAILABLE | Source (API, S3) still failing after retries [FAILED] | None; operations is alerted and the run is retried |
| F-RESUBMIT-PARENT | resubmitOf names a run that does not exist, belongs to another partner, or is not a loaded run [REJECTED_FILE] | Use the run id from the rejects export |

## 8.2 Record-level rules

**Table 11. Record-level rules**

| Code | Field | Rule |
|---|---|---|
| R-MALFORMED | row | Row cannot be parsed (wrong column count, broken quoting, longer than 64 KB) |
| R-REQUIRED | any required field | Required value missing or blank (one entry per missing field) |
| R-GTIN-FORMAT | gtin | Not exactly 12 digits, or contains characters other than 0-9 |
| R-GTIN-CHECKDIGIT | gtin | GS1 mod-10 check digit does not match (Appendix C) |
| R-GTIN-RESTRICTED | gtin | All zeros, or a GS1 restricted-circulation number (first digit 2 or 4) that is not globally unique |
| R-SKU-FORMAT | partner_sku | Longer than 64 characters or contains characters outside letters, digits and - _ . |
| R-NAME-LENGTH | product_name | Shorter than 3 or longer than 255 characters |
| R-PRICE-FORMAT | mrp, price | Not a plain decimal with at most 2 decimal places (thousand separators and currency symbols are rejected) |
| R-PRICE-NONPOSITIVE | mrp, price | Zero or negative |
| R-PRICE-RANGE | mrp, price | Above the configured ceiling (default ₹1,00,00,000) |
| R-PRICE-ABOVE-MRP | price | Selling price greater than MRP |
| R-CURRENCY | currency | Present and not an ISO 4217 code (RS, Rs., ₹), or a real code other than INR (USD); the message says which. Case and spaces ignored |
| R-CATEGORY | category | Not in the configured category list |
| R-GST-RATE | gst_rate | Present and not in the configured list of GST rates |
| R-HSN-FORMAT | hsn_code | Present and not 4, 6 or 8 digits |
| R-URL | image_url | Present and not an absolute https URL |
| R-STATUS | status | Present and not ACTIVE or DISCONTINUED |
| R-UNIT-OF-MEASURE | unit_of_measure, net_quantity | Unknown unit, or quantity not a positive number |
| R-DATE-FORMAT | launch_date, discontinue_date | Not strict ISO yyyy-MM-dd, or not a real calendar date (2026-02-30, 2025-02-29, 2026-4-1, 01-04-2026) (v1.4) |
| R-DATE-RANGE | launch_date, discontinue_date | Before the configured earliest date (2000-01-01) or more than the configured days (365) after today in IST (v1.4) |
| R-DATE-ORDER | discontinue_date | Before launch_date; checked only when both dates are valid (v1.4) |
| R-DUP-IN-FILE | gtin | Same GTIN appears again in the file with identical content: first row kept, later rows rejected |
| R-DUP-CONFLICT | gtin / partner_sku | Same GTIN (or SKU) appears again with different content: all occurrences rejected, because we cannot tell which is right |
| R-SKU-GTIN-CONFLICT | partner_sku | SKU already belongs to a different GTIN for this partner in the catalog |
| R-REJECT-REF | reject_ref | Resubmitted row carries a reject_ref that is unknown, from another run, or already resolved |

Values are normalised before checking: leading and trailing spaces are trimmed, GTINs must be exactly 12 digits and are stored as sent, and empty strings count as missing. The GST rate list and category list are configuration, not code, so a change in the GST schedule does not need a release. The default GST list reflects the rates in force after the September 2025 rationalisation (0, 0.25, 3, 5, 18 and 40 percent) and must be checked against the current notification before go-live.

## 8.3 Duplicate handling

- **Duplicate file:** detected by SHA-256 of the file bytes per partner, recorded in `ingested_file` when a run reaches any processed outcome. A file whose run FAILED for technical reasons can be sent again.
- **Duplicate rows in a file:** detected without holding the file in memory, using unique keys (run_id, gtin) and (run_id, partner_sku) on `staging_record`. On a key clash the hashes are compared: identical rows reject only the later row (R-DUP-IN-FILE); different rows mark the staged row as CONFLICT and reject both (R-DUP-CONFLICT).
- **Same GTIN across partners:** allowed. Each partner's offer is its own row.

## 8.4 Reject threshold and quarantine

If more than the partner's threshold of rows is rejected (default 25%, configurable per partner), the file is probably broken as a whole (shifted columns, wrong export). Loading the good 70% would mix two versions of the catalog. The run is therefore marked **QUARANTINED**: rejects are stored, nothing is promoted, and an alert is sent. An admin reviews the rejects and calls `POST /api/v1/runs/{id}/approve` to promote the valid rows or `/discard` to drop them. Staged records are kept until the admin decides. Approve is refused with 409 when the run has no valid rows (`NO_VALID_ROWS`) or its staged rows are incomplete (`STAGED_ROWS_MISSING`).

**Uploads go back to the uploader, not to an admin.** This section applies to automatic feeds (nightly, S3, folder, partner API). For a REST upload:

- Too many rejected rows: the file is refused (REJECTED_FILE, 422 `TOO_MANY_REJECTS`) with the rows to correct. The same or a corrected file can be sent at once.
- The deactivation guard is exceeded, up to `uploads.confirm-max-pct` (50%): the run waits with F-DEACT-CONFIRM. The answer lists the products and whether each is missing from the file or its row was rejected. The uploader calls `/confirm` or `/cancel`. Confirm is refused after 24 hours (`CONFIRMATION_EXPIRED`) or when another file was loaded in between (`NEWER_FILE_LOADED`).
- Above that share: F-DEACT-GUARD, and an admin decides as for automatic feeds. The uploader can still cancel.

## 8.5 Rejected record contents

Each rejected row stores the run, partner, row number, GTIN and SKU when readable, the primary reason code, the full list of reasons as JSON (code, field, message, offending value), and the original row text exactly as received. The export endpoint returns the original columns plus `row_number`, `reason_codes` and `reason_messages`, so the partner can fix the rows and send them back. Cells that start with = + - @ are escaped in exports to prevent CSV formula injection. Each exported row also carries a `reject_ref`, used to resubmit the fixed row (section 9.2).

## 8.6 File template and rules download (v1.1)

Suppliers get the format from the service itself, so the document they read can never drift from the rules the service applies. Each validation rule describes itself (code, field, constraint, message, partner action) and the template endpoints are generated from that metadata at runtime.

- `GET /api/v1/templates/catalog.csv`: the canonical header plus two valid example rows.
- `GET /api/v1/templates/rules`: JSON with every column (required, type, format, example), every file and record rule with its reason code and partner action, and the limits in force (file size, rows, row length).

Template endpoints are open to every authenticated role, including PARTNER, and are cached (ETag) because they only change when rules or limits change.

## 8.7 Dry run: validate without loading (v1.1)

`POST /api/v1/ingestions/uploads?mode=validate` runs a file through exactly the same flow (file guard, parse, map, every record rule and in-file duplicate detection) and stops before promotion. It lets a supplier check a new export before sending it for real.

- The run is recorded with `run_mode = VALIDATE_ONLY` and ends with status **VALIDATED**. Rejects are stored like any run, so the same reject APIs and CSV export work.
- No product is written, the products a FULL file would switch off are only reported, the partner lock is not taken (a dry run can run while a real run is active), and the file hash is not added to `ingested_file`, so the same file can be loaded afterwards.
- A duplicate of an already loaded file is reported as a warning in the result instead of stopping the dry run.
- Uploads are at most 5 MB and 10,000 rows, so a dry run is answered synchronously: the response (200) contains a summary in plain words, totals, reject ratio, whether the file would be rejected or need a decision, the first rejected rows, the products that would be switched off and the top reasons. It has no links; the run id still works with the run and rejects APIs.
- Dry runs are limited to 20 per partner per hour and their rejects and staging rows are purged after 7 days.

# 9. Run lifecycle and history

Every execution, whatever started it, creates one `sync_run` row before any work begins. The run moves through a small state machine enforced in the domain layer; illegal transitions throw an exception.

**Figure 6. Run state machine**

```mermaid
stateDiagram-v2
  [*] --> IN_PROGRESS: run row created
  IN_PROGRESS --> SKIPPED_DUPLICATE: same SHA-256 already processed
  IN_PROGRESS --> REJECTED_FILE: file-level rule failed
  IN_PROGRESS --> VALIDATED: dry run finished
  IN_PROGRESS --> QUARANTINED: reject ratio or deactivation guard exceeded
  IN_PROGRESS --> SUCCEEDED: promoted, 0 rejects
  IN_PROGRESS --> COMPLETED_WITH_REJECTS: promoted, some rejects
  IN_PROGRESS --> FAILED: technical error after retries / abandoned
  QUARANTINED --> SUCCEEDED: approve (ADMIN)
  QUARANTINED --> COMPLETED_WITH_REJECTS: approve (ADMIN)
  QUARANTINED --> DISCARDED: discard (ADMIN)
  FAILED --> [*]: retry creates a new run
  SUCCEEDED --> [*]
  COMPLETED_WITH_REJECTS --> [*]
  SKIPPED_DUPLICATE --> [*]
  REJECTED_FILE --> [*]
  DISCARDED --> [*]
  VALIDATED --> [*]
```

<sub>Rendered image: [images/08-state.png](images/08-state.png)</sub>

**Table 12. Run statuses**

| Status | Meaning | Products changed? |
|---|---|---|
| IN_PROGRESS | Lock held, input being processed; heartbeat updated every chunk | Not yet |
| SUCCEEDED | All records valid and promoted | Yes |
| COMPLETED_WITH_REJECTS | Valid records promoted, some rejected (under threshold) | Yes |
| QUARANTINED | Over reject threshold or deactivation guard; waiting for an admin | No |
| DISCARDED | Quarantined run discarded by an admin | No |
| REJECTED_FILE | A file-level rule failed | No |
| SKIPPED_DUPLICATE | File already processed | No |
| VALIDATED | Dry run finished; report available (v1.1) | No, by design |
| FAILED | Technical failure after retries, or abandoned by a crashed instance | No, or partly re-runnable (idempotent) |

The run row records: public run id (UUID), partner, run mode (LOAD or VALIDATE_ONLY), trigger type (SCHEDULED, MANUAL, UPLOAD, FOLDER, RETRY, RESUBMIT), source type, who triggered it (user or client id), file name, size and hash, archive location, counts (total, valid, rejected, inserted, updated, unchanged, deactivated), reject ratio, error code and message, attempt number and parent run for retries, the instance that ran it, and start, heartbeat and finish times. Run history is kept for 12 months.

## 9.1 Idempotency and restart

- A retry (`POST /api/v1/runs/{id}/retry`) creates a new run linked by `parent_run_id` and re-reads the archived raw input, so it does not depend on the partner sending the file again.
- Uploads accept an optional `Idempotency-Key` header; a repeated request with the same key returns the original run instead of creating a new one.
- Promotion is idempotent (section 7.6), so a run that died during promotion can be retried safely.

## 9.2 Resubmitting only the fixed rejects (v1.1)

A supplier with 300 rejected rows out of 100,000 should not have to resend the whole catalog. The rejects export gives them exactly the rows to fix, and a resubmission sends back only those rows.

1. The supplier gets the rejected-rows file: attached to the run summary email, or from `GET /api/v1/runs/{runId}/rejects/export` (the same file). One line per rejected row: `row_number`, `reject_ref` (a UUID), every template column as they sent it, `error_description` (every problem of the row in plain words) and `how_to_fix` (the fix in one line).
2. They correct the values in the same file and upload it as it is with `POST /api/v1/ingestions/uploads?resubmitOf={runId}`. A resubmit accepts and ignores `row_number`, `error_description` and `how_to_fix`; a normal upload still refuses them (F-HEADER).
3. The new run has trigger RESUBMIT and `parent_run_id` = the original run. It goes through the same flow and the same rules. Each `reject_ref` must belong to the parent run and still be open; otherwise the row is rejected with R-REJECT-REF.
4. When a resubmitted row is loaded, its original reject is marked RESOLVED with `resolved_by_run_id` and `resolved_at`. A row that fails again gets a new reject that points to the previous one (`previous_reject_id`), and the original stays OPEN.
5. The run detail of the original run shows open and resolved counts, so operators and suppliers can see when a run is fully fixed.

A resubmission is a partial file by nature, so it never triggers deactivation, even for FULL-feed partners. The reject threshold and duplicate-file checks apply as normal, and the partner lock is taken because products are written. Rows without a `reject_ref` are accepted too and treated as normal upserts, which keeps the feature forgiving for spreadsheet edits.

# 10. Concurrency and distributed locking

- **Lock scope:** one lock per partner, named `catalog-sync:{partnerCode}`, in the ShedLock table. Scheduled runs use `@SchedulerLock`; manual triggers, uploads, resubmissions and the folder channel in polling mode take the same lock through ShedLock's `LockingTaskExecutor`. So a scheduled run and a manual run for the same partner can never overlap, on one instance or many, while different partners run in parallel (up to 4 at a time per instance).
- **Timings:** `lockAtMostFor` 2 hours (the longest expected run with margin), extended by a keep-alive while the run is still heartbeating, so a long run does not lose its lock and a crashed instance releases it automatically. `lockAtLeastFor` 1 minute on scheduled jobs stops clock skew between instances from running the nightly job twice.
- **Behaviour when busy:** manual trigger and upload return **409 RUN_IN_PROGRESS** with the active run id. A queued run would surprise the caller, and the partner can retry when they see the run finish. The scheduler skips the partner, logs it and counts it in a metric; the next nightly run picks it up.
- **Dry runs** do not take the lock, because they never write products.
- **Folder and S3 discovery on many instances:** files are claimed through Spring Integration's accept-once filter backed by the JDBC metadata store, whose put-if-absent is atomic in MySQL. Only one instance can claim a given file.
- **Second line of defence:** the unique key on `ingested_file (partner_id, file_hash)` and optimistic `version` columns on product and partner rows mean that even a lock bug cannot double-load data.

**Figure 7. On-demand upload, with duplicate and busy-lock cases**

```mermaid
sequenceDiagram
  autonumber
  actor U as Partner or operator
  participant SEC as Security filter (API key / JWT)
  participant C as IngestionController
  participant O as RunOrchestrator
  participant DB as MySQL
  participant S3 as Object storage
  participant F as Ingestion flow (async)
  U->>SEC: POST /api/v1/ingestions/uploads (file, partnerCode)
  Note over U,SEC: ?mode=validate = dry run · ?resubmitOf={runId} = resubmit fixed rejects
  SEC->>SEC: authenticate, PARTNER limited to own partnerCode
  SEC->>C: forward
  C->>C: size ≤ 5 MB, .csv, stream to temp file + SHA-256
  C->>DB: hash already processed for partner?
  alt duplicate file (load mode)
    C-->>U: 409 DUPLICATE_FILE {originalRunId}
  else new file or dry run
    C->>O: submit(partner, file, mode)
    alt dry run
      O->>DB: INSERT sync_run (VALIDATE_ONLY), no lock
      O->>F: validate only
      C-->>U: 200 summary
    else load or resubmit
      O->>DB: tryLock catalog-sync:{partner}
      alt run in progress
        C-->>U: 409 RUN_IN_PROGRESS {activeRunId}
      else lock acquired
        O->>DB: INSERT sync_run (UPLOAD or RESUBMIT, parent_run_id)
        O->>S3: put raw/{partner}/{date}/{runId}_{file}
        O->>F: send CatalogBatch (async)
        C-->>U: 200 / 422 result, or 202 {runId} after sync-timeout
      end
    end
  end
  U->>C: GET /api/v1/runs/{runId}
  C-->>U: 200 status, counts, open / resolved rejects
  U->>C: GET /api/v1/runs/{runId}/rejects/export
  C-->>U: text/csv (reject_ref + original row + reasons)
```

<sub>Rendered image: [images/06-seq-upload.png](images/06-seq-upload.png)</sub>

# 11. Reliability and failure handling

## 11.1 Retry and backoff

**Table 13. Retry policies**

| Dependency | Retried on | Policy | When exhausted |
|---|---|---|---|
| Partner REST API | Timeout, connection reset, 429, 502, 503, 504 | 5 attempts; exponential backoff 2 s → 32 s, ±20% jitter; honour Retry-After (max 60 s) | Run FAILED (F-SOURCE-UNAVAILABLE); one run-level retry after 30 min; alert |
| S3 | Throttling, 5xx, network errors | AWS SDK standard retry mode (3 attempts) plus 3 application attempts with backoff | Run FAILED; alert |
| MySQL | Deadlock, lock wait timeout, lost connection | 3 attempts per chunk transaction, 200 ms → 800 ms | Run FAILED; retry re-promotes idempotently |
| SNS publish (outbox relay) | Any error | Outbox row retried with backoff up to 24 hours (1 min → 1 h) | Outbox row FAILED; metric and error log; health shows DEGRADED |
| SMTP email | Any error | SQS redelivery; visibility timeout 60 s | After 3 receives the message goes to the DLQ; alarm on DLQ depth |

Permanent errors (bad credentials, HTTP 400/401/403/404, validation errors, file rules) are never retried. Retrying them only delays the alert.

## 11.2 Failure modes

**Table 14. Failure modes and behaviour**

| Failure | Detection | Behaviour | Data impact |
|---|---|---|---|
| Partner API down | Retries exhausted | Run FAILED, alert, automatic retry in 30 min | None: nothing promoted |
| File broken (shifted columns, wrong export) | Reject ratio over threshold | QUARANTINED, alert, admin decides | None until approved |
| Truncated full feed | Deactivation guard | QUARANTINED, alert | None until approved |
| Instance crashes mid-run | Heartbeat older than 10 min (recovery job every 5 min) | Run FAILED (ABANDONED); lock expires; operator or auto retry | At most some chunks promoted; retry completes them idempotently |
| Database unavailable | Health check DOWN; JDBC errors | Runs fail fast; readiness probe takes the instance out of the load balancer | None |
| SNS / email unavailable | Publish errors | Alerts wait in the outbox and are sent later | None; alerts delayed, not lost |
| Same file sent twice | Hash match | SKIPPED_DUPLICATE / 409 | None |
| Two triggers at once | Lock busy | 409 RUN_IN_PROGRESS, or scheduler skip | None |

**Figure 8. Failure path: retries, failed run, alert delivery and crash recovery**

```mermaid
sequenceDiagram
  autonumber
  participant O as RunOrchestrator
  participant R as PartnerApiClient (RetryTemplate)
  participant API as Partner API
  participant DB as MySQL
  participant OB as Outbox relay
  participant SNS as SNS catalog-sync-alerts
  participant SQS as SQS queue + DLQ
  participant M as Email notifier
  O->>R: fetchPage(n)
  loop up to 5 attempts, backoff 2 s → 32 s + jitter
    R->>API: GET page n
    API-->>R: 503 / timeout
  end
  R-->>O: TransientSourceException (exhausted)
  O->>DB: TX: run FAILED (F-SOURCE-UNAVAILABLE), staging discarded, outbox RUN_FAILED + RUN_SUMMARY
  O->>DB: release lock
  O->>O: schedule one run-level retry in 30 min
  OB->>DB: read PENDING outbox rows
  OB->>SNS: publish events (JSON)
  alt SNS unavailable
    OB->>DB: attempts + 1, next_attempt_at = backoff
  else published
    OB->>DB: outbox SENT
    SNS->>SQS: fan-out
    M->>SQS: long poll
    M->>M: render email (ops alert or supplier summary)
    M->>M: send via SMTP (SES), or write to data/mail (LOG)
    Note right of M: 3 failed deliveries → DLQ, alarm on depth
  end
  Note over O,DB: Instance crash: recovery job marks stale IN_PROGRESS runs FAILED (ABANDONED). Retry re-reads the archived file, upsert is idempotent
```

<sub>Rendered image: [images/07-seq-failure.png](images/07-seq-failure.png)</sub>

# 12. Notifications and alerting

**Decision:** the application writes alert events to a transactional outbox in the same transaction that finalises the run. An outbox relay publishes them through a `NotificationPublisher` port to an SNS topic (`catalog-sync-alerts`). An SQS queue subscribed to the topic feeds the email notifier, which sends email over SMTP through Amazon SES (SMTP interface) on AWS. On the laptop the in-process publisher replaces SNS/SQS and emails are written to `data/mail` (log delivery).

**Why:** email over SMTP is the simplest channel that works locally and on AWS with the same code. Putting SNS and SQS in front of it meets the requirement for SQS/SNS alerts, makes delivery retryable with a dead-letter queue, and lets other consumers (a ticketing system, Slack or Teams through a webhook, a data-quality dashboard) subscribe later without touching the service. The outbox guarantees that an alert is sent once the run is committed, even if SNS is down at that moment.

**Table 15. Notification events**

| Event | When | Recipients | Severity |
|---|---|---|---|
| RUN_FAILED | Run ends FAILED (including abandoned) | Operations distribution list | High |
| RUN_QUARANTINED | Threshold or deactivation guard tripped | Operations + partner contact (optional) | High |
| FILE_REJECTED | File-level rule failed | Partner contact + operations | Medium |
| RUN_SUMMARY (v1.1, rows v1.5) | After every loaded or resubmitted run, whatever the outcome; groups the rejected rows by reason and attaches a CSV of all of them | That partner's own contacts with summaries enabled | Info |
| DLQ_NOT_EMPTY / OUTBOX_STUCK | Alert delivery itself failing | On-call (CloudWatch or Prometheus alarm) | High |

Each operations message carries the run id, partner, status, counts, top five reason codes with counts, error message, and links to `GET /api/v1/runs/{id}` and the rejects export. Operations messages contain no product data beyond counts. The notification event on SNS/SQS never carries product rows; only the supplier's own run summary email shows rows, read from the database when the email is built (12.1).

## 12.1 Supplier run summary (v1.1)

Failure alerts tell our team something went wrong; suppliers also need to know what happened when nothing went wrong. After every LOAD or RESUBMIT run reaches a final status, the run finaliser writes a RUN_SUMMARY event to the same outbox, and the same SNS → SQS → email notifier delivers it to the partner's contacts.

- **Contents:** partner, run id, file name, received at, status in plain words ("Loaded with 312 rejected rows"), rows received, loaded (inserted, updated, unchanged), rejected, deactivated, and links to the run and the template. The rejected rows travel as an attached file, never as a link to the export (a supplier cannot open our API from an email). Quarantined and rejected files say what happens next.
- **Why rows were rejected (v1.5):** a grouped summary, one line per reason with its description in plain words, the code in brackets, the number of rows and how to fix it.
- **Which row failed for which reason:** not in the body, which stays short. The attached `rejected-rows-<partner>-<run>.csv` has one line per rejected row (row_number, reject_ref, every template column as sent, error_description, how_to_fix): the same file as the rejects export, with formula-injection protection. The email ends with what to do next: resend only the fixed rows (`?resubmitOf=<run>`), or the whole file when nothing was loaded.
- **Format:** HTML with a plain-text alternative in the same message (multipart/alternative), so clients that do not show HTML lose nothing. Operations alerts stay plain text.
- **Recipients:** the `partner_contact` table holds one or more contacts per partner, each with flags for summaries and for failure notices. Admins manage them through the partner API.
- **Noise control:** per partner, summaries can be set to EVERY_RUN (default), REJECTS_ONLY or OFF. Dry runs do not send email, because the caller gets the report directly.
- **Safety:** the rows in a summary are the partner's own data, and the summary goes only to that partner's contacts with summaries enabled, never to operations lists or other partners. The SNS/SQS event carries counts and links only; the notifier reads the rejected rows from the database when it builds the email, so no product data passes through the message bus. The links require the partner's own credentials.

# 13. Housekeeping, deactivation and retention

## 13.1 Deactivation

- **Discontinued by the partner:** a row with `status = DISCONTINUED` sets the product to DISCONTINUED with `deactivated_at`. It no longer appears in default product searches.
- **Missing from a full feed:** after a successful promotion of a FULL-feed partner, active products whose `last_seen_run_id` is older than this run become INACTIVE with reason NOT_IN_FEED. Before promotion, the service counts how many products this would affect; if it exceeds the deactivation guard (default 20% of the partner's active products), the run is quarantined instead.
- **Coming back:** an inactive product that appears again in a later feed is reactivated and counted as updated.
- PARTIAL-feed partners never have products deactivated for being absent; they must send DISCONTINUED rows.
- A FULL-feed snapshot must arrive complete in one run: one file (up to 10,000 rows) or one API pull. Partners with larger catalogs on files are configured as PARTIAL.

## 13.2 Scheduled jobs

**Table 16. Scheduled jobs (all ShedLock-protected, times in IST)**

| Job | Schedule | What it does |
|---|---|---|
| Nightly sync | 02:00 daily | Runs every enabled API, S3 and folder partner, up to 4 partners in parallel per instance |
| Folder scan | Part of nightly sync (02:00); optional polling every 30 s | Claims new stable files in the shared folder; polling only when folder.mode = POLLING |
| Outbox relay | Every 10 s | Publishes pending notification events |
| Stale-run recovery | Every 5 min | Marks IN_PROGRESS runs with a heartbeat older than 10 min as FAILED (ABANDONED) |
| Reject cleanup | 03:30 daily | Deletes rejected records older than 90 days in batches of 5,000 |
| Staging cleanup | 03:45 daily | Deletes staging rows of finished runs older than 7 days (QUARANTINED runs keep theirs until decided), and rejects of dry runs older than 7 days |
| Inactive product purge | 04:00 Sunday | Deletes products INACTIVE or DISCONTINUED for more than 180 days, with their price history |
| Run history purge | 04:30 on the 1st | Deletes runs older than 12 months that have no remaining rejects |
| Rotated key cleanup | Every hour at :15 | Removes the hash of previous API keys whose rotation grace period has ended (they are already refused at login), with one AUDIT line each |

Raw files are kept in object storage for 400 days through an S3 lifecycle rule (a nightly job does the same in the filesystem fallback), so the original file behind any rejected record is available as long as the record is. All retention periods are configuration properties.

# 14. Data model

MySQL 8.4 with InnoDB, `utf8mb4` and `DATETIME(3)` in UTC. Schema changes are Flyway migrations (`V1__baseline.sql`, `V2__reason_codes.sql`, …). ShedLock and the Spring Integration metadata store (`INT_METADATA_STORE`) use their standard tables, created by the same migrations.

**Figure 9. Entity-relationship diagram**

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

**Table 17. Tables**

| Table | Purpose | Key constraints and indexes | Typical size |
|---|---|---|---|
| partner | Partner configuration: source, feed type, thresholds, summary mode | UK code | ≤ 100 rows |
| partner_contact (v1.1) | Supplier contacts for run summaries and failure notices | idx partner_id; UK (partner_id, email) | a few per partner |
| product | Current catalog, one row per partner offer | UK (partner_id, gtin), UK (partner_id, partner_sku); idx gtin; CHECK gtin = 12 digits; idx (status, deactivated_at); idx (brand), (category) | ~5 M rows |
| product_price_history | MRP and price changes per run | idx (product_id, changed_at) | grows with changes |
| sync_run | Run history | UK run_uuid; idx (partner_id, started_at); idx (status, heartbeat_at) | ~20 k rows/year |
| ingested_file | Processed file hashes for duplicate detection | UK (partner_id, file_hash) | one per file |
| staging_record | Validated records waiting for promotion | PK (run_id, row_number); UK (run_id, gtin); UK (run_id, partner_sku) | transient, 7 days |
| rejected_record | Rejected rows with reasons, original content and resolution (v1.1) | UK reject_ref; idx (run_id, row_number); idx (partner_id, gtin); idx (resolution, run_id); idx (created_at) | 90 days |
| reason_code | Reason code catalogue | PK code | ~35 rows |
| notification | Pending and sent alert events | idx (status, next_attempt_at) | small |
| api_client | Machine clients with hashed API keys and roles | UK client_id | small |
| shedlock, INT_METADATA_STORE | Locks and accept-once file tracking | PK name / (METADATA_KEY, REGION) | small |

## 14.1 Core DDL

```sql
CREATE TABLE product (
  id                  BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
  partner_id          BIGINT        NOT NULL,
  gtin                CHAR(12)      NOT NULL,   -- exactly 12 digits, unique per partner
  partner_sku         VARCHAR(64)   NOT NULL,
  name                VARCHAR(255)  NOT NULL,
  brand               VARCHAR(100)  NOT NULL,
  category            VARCHAR(100)  NOT NULL,
  description         TEXT          NULL,
  mrp                 DECIMAL(12,2) NOT NULL,
  price               DECIMAL(12,2) NOT NULL,
  currency            CHAR(3)       NOT NULL DEFAULT 'INR',
  gst_rate            DECIMAL(5,2)  NULL,
  hsn_code            VARCHAR(8)    NULL,
  unit_of_measure     VARCHAR(10)   NULL,
  net_quantity        DECIMAL(12,3) NULL,
  image_url           VARCHAR(1000) NULL,
  launch_date         DATE          NULL,
  discontinue_date    DATE          NULL,
  status              ENUM('ACTIVE','INACTIVE','DISCONTINUED') NOT NULL DEFAULT 'ACTIVE',
  inactive_reason     VARCHAR(40)   NULL,
  record_hash         CHAR(64)      NOT NULL,
  first_seen_run_id   BIGINT        NOT NULL,
  last_seen_run_id    BIGINT        NOT NULL,
  last_changed_run_id BIGINT        NOT NULL,
  deactivated_at      DATETIME(3)   NULL,
  version             INT           NOT NULL DEFAULT 0,
  created_at          DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at          DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_product_partner_gtin UNIQUE (partner_id, gtin),
  CONSTRAINT uk_product_partner_sku  UNIQUE (partner_id, partner_sku),
  CONSTRAINT fk_product_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT ck_product_price CHECK (price > 0 AND mrp > 0 AND price <= mrp),
  INDEX idx_product_gtin (gtin),
  INDEX idx_product_status (status, deactivated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE sync_run (
  id             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  run_uuid       CHAR(36)     NOT NULL,
  partner_id     BIGINT       NOT NULL,
  run_mode       VARCHAR(20)  NOT NULL DEFAULT 'LOAD',   -- LOAD | VALIDATE_ONLY
  trigger_type   VARCHAR(20)  NOT NULL,                  -- … | RETRY | RESUBMIT
  source_type    VARCHAR(20)  NOT NULL,
  triggered_by   VARCHAR(100) NOT NULL,
  status         VARCHAR(30)  NOT NULL,
  file_name      VARCHAR(255) NULL,
  file_size      BIGINT       NULL,
  file_hash      CHAR(64)     NULL,
  raw_location   VARCHAR(500) NULL,
  total_count    INT NOT NULL DEFAULT 0,  valid_count    INT NOT NULL DEFAULT 0,
  rejected_count INT NOT NULL DEFAULT 0,  inserted_count INT NOT NULL DEFAULT 0,
  updated_count  INT NOT NULL DEFAULT 0,  unchanged_count INT NOT NULL DEFAULT 0,
  deactivated_count INT NOT NULL DEFAULT 0,
  reject_ratio   DECIMAL(5,2) NULL,
  error_code     VARCHAR(40)  NULL,
  error_message  VARCHAR(1000) NULL,
  attempt        INT          NOT NULL DEFAULT 1,
  parent_run_id  BIGINT       NULL,
  instance_id    VARCHAR(100) NOT NULL,
  started_at     DATETIME(3)  NOT NULL,
  heartbeat_at   DATETIME(3)  NOT NULL,
  finished_at    DATETIME(3)  NULL,
  CONSTRAINT uk_run_uuid UNIQUE (run_uuid),
  CONSTRAINT fk_run_partner FOREIGN KEY (partner_id) REFERENCES partner (id),
  CONSTRAINT fk_run_parent FOREIGN KEY (parent_run_id) REFERENCES sync_run (id),
  INDEX idx_run_partner_started (partner_id, started_at),
  INDEX idx_run_status_heartbeat (status, heartbeat_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE rejected_record (
  id                  BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
  reject_ref          CHAR(36)    NOT NULL,            -- public row reference (v1.1)
  run_id              BIGINT      NOT NULL,
  partner_id          BIGINT      NOT NULL,
  row_number          INT         NOT NULL,
  gtin                VARCHAR(20) NULL,
  partner_sku         VARCHAR(64) NULL,
  primary_reason_code VARCHAR(40) NOT NULL,
  reasons             JSON        NOT NULL,
  raw_record          TEXT        NOT NULL,
  resolution          ENUM('OPEN','RESOLVED') NOT NULL DEFAULT 'OPEN',
  resolved_by_run_id  BIGINT      NULL,
  resolved_at         DATETIME(3) NULL,
  previous_reject_id  BIGINT      NULL,
  created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_rej_ref UNIQUE (reject_ref),
  CONSTRAINT fk_rej_run    FOREIGN KEY (run_id) REFERENCES sync_run (id) ON DELETE CASCADE,
  CONSTRAINT fk_rej_reason FOREIGN KEY (primary_reason_code) REFERENCES reason_code (code),
  INDEX idx_rej_run (run_id, row_number),
  INDEX idx_rej_partner_gtin (partner_id, gtin),
  INDEX idx_rej_created (created_at),
  INDEX idx_rej_resolution (resolution, run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE partner_contact (
  id               BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  partner_id       BIGINT       NOT NULL,
  name             VARCHAR(100) NOT NULL,
  email            VARCHAR(255) NOT NULL,
  notify_summary   BOOLEAN      NOT NULL DEFAULT TRUE,
  notify_failures  BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uk_contact UNIQUE (partner_id, email),
  CONSTRAINT fk_contact_partner FOREIGN KEY (partner_id) REFERENCES partner (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
```

The remaining tables follow the ER diagram. Product rows reference runs by id without foreign keys, so purging old runs never blocks on product rows. Rejected records cascade with their run.

# 15. API design

## 15.1 Conventions

- **Versioning:** the major version is in the path (`/api/v1/...`), configured through Spring Framework 7 API versioning. Breaking changes go to `/api/v2` while v1 stays available for at least one release cycle; additive changes stay in v1.
- **Authentication:** `Authorization: Bearer <JWT>` for people, `X-API-Key: <key>` for machine clients (section 16).
- **Pagination:** `page` (from 0), `size` (default 50, maximum 200), `sort=field,asc|desc`. Responses carry `content`, `page`, `size`, `totalElements`, `totalPages`.
- **Errors:** RFC 9457 Problem Details (`application/problem+json`) with `type`, `title`, `status`, `detail`, `instance`, plus `code` (for example RUN_IN_PROGRESS) and `correlationId`. Field errors are listed under `errors`.
- **Sync and async:** uploads and confirmations wait and answer with the result (`uploads.sync-response=true`, the default). They return **202 Accepted** with the run id when the file takes longer than `uploads.sync-timeout` (30 s) or when the setting is false. Triggers return 202 with the list of files being processed, or 200 when there are no new files.
- **Ids:** public ids are UUIDs; database ids are never exposed. Times are ISO-8601 in UTC with offset.

## 15.2 Endpoints (v1)

**Table 18. REST endpoints**

| Method and path | Purpose | Roles |
|---|---|---|
| GET /api/v1/products | Search products: gtin, sku, partner, brand, category, status, q (name contains), page, size, sort | VIEWER, OPERATOR, ADMIN; PARTNER (own) |
| GET /api/v1/products/{id} | Product detail | as above |
| GET /api/v1/products/{id}/price-history | MRP and price changes of one product, newest first, with run ids (paged, 20 by default) | as above |
| POST /api/v1/ingestions/uploads | Upload a CSV (multipart: file, partnerCode); 200 with the result, 202 when it takes too long, 400 when the file is not a .csv, is empty or is over 5 MB (checked first, no run is created), 409 DUPLICATE_FILE / RUN_IN_PROGRESS, 415, 422 file refused | OPERATOR, ADMIN; PARTNER (own) |
| POST /api/v1/ingestions/uploads?mode=validate | Dry run (v1.1): validate only, no load; 200 with summary | OPERATOR, ADMIN; PARTNER (own) |
| POST /api/v1/ingestions/uploads?resubmitOf={runId} | Resubmit fixed rejects (v1.1); rows keep their reject_ref; 200 or 202 | OPERATOR, ADMIN; PARTNER (own) |
| POST /api/v1/runs | Manual trigger {partnerCode}; 202 with the files being processed (runId for a partner API), 200 NO_FILES when nothing is new, skipped files with the reason; 409 RUN_IN_PROGRESS, 422 NO_PULL_SOURCE / FOLDER_NOT_FOUND, 503 SOURCE_UNAVAILABLE | OPERATOR, ADMIN |
| GET /api/v1/runs | Run history: partner, status, trigger, from, to | VIEWER+; PARTNER (own) |
| GET /api/v1/runs/{runId} | Run detail: status, counts, timings, file, errors, top reasons | VIEWER+; PARTNER (own) |
| GET /api/v1/runs/{runId}/report | Upload report: result, rows to correct, products that would be switched off | VIEWER+; PARTNER (own) |
| GET /api/v1/runs/{runId}/deactivations | All products a waiting FULL file would switch off (paged) | VIEWER+; PARTNER (own) |
| POST /api/v1/runs/{runId}/confirm \| /cancel | Decide on your own waiting upload | the uploader, ADMIN |
| GET /api/v1/runs/{runId}/rejects | Rejected records of a run (paged JSON), filter by reasonCode and resolution (OPEN, RESOLVED) | VIEWER+; PARTNER (own) |
| GET /api/v1/runs/{runId}/rejects/export | Rejected-rows file (row_number, reject_ref, template columns as sent, error_description, how_to_fix), streamed; open rejects only by default | VIEWER+; PARTNER (own) |
| GET /api/v1/runs/{runId}/file | Download the archived original file (pre-signed URL on AWS) | OPERATOR, ADMIN; PARTNER (own) |
| POST /api/v1/runs/{runId}/retry | Re-run a FAILED run from its archived input | OPERATOR, ADMIN |
| POST /api/v1/runs/{runId}/approve \| /discard | Decide on a QUARANTINED run | ADMIN |
| GET /api/v1/rejects | Search rejects across runs: partner, gtin, sku, reasonCode, from, to ("why wasn't my product updated?") | VIEWER+; PARTNER (own) |
| GET /api/v1/reason-codes | Reason code catalogue with partner actions | any authenticated |
| GET /api/v1/templates/catalog.csv \| /rules | File template and rules (v1.1) | any authenticated |
| POST /api/v1/partners | Onboard a partner: code, name, feed and source type, optional thresholds, summary mode and contacts. API settings required for sourceType API and refused for others. 201 + Location; 409 PARTNER_EXISTS; 400 INVALID_PARTNER. Creates inbound/{CODE} for a FOLDER partner. Audit logged | ADMIN |
| GET \| PUT /api/v1/partners/{code} | Read or update partner configuration (thresholds, feed type, summary mode) | GET: OPERATOR+; PUT: ADMIN |
| GET \| POST \| DELETE /api/v1/partners/{code}/contacts | Manage supplier contacts for summaries and notices (v1.1) | GET: OPERATOR+; POST/DELETE: ADMIN |
| POST \| DELETE /api/v1/api-clients | Create (key shown once) or revoke machine clients | ADMIN |
| POST /api/v1/api-clients/{clientId}/rotate | New key (shown once); the previous key works until `previousKeyExpiresAt` (default 7 days), then it is refused | ADMIN |
| /swagger-ui.html, /v3/api-docs | OpenAPI 3.1 documentation | public locally; ADMIN or internal on AWS |
| /actuator/health/liveness \| readiness | Probes | public |
| /actuator/prometheus, /metrics, /info | Metrics and build info | internal network or ADMIN |

## 15.3 Examples

```http
POST /api/v1/ingestions/uploads        (X-API-Key: ck_live_…)
Content-Type: multipart/form-data; file=catalog_2026-12-20.csv; partnerCode=AMBIENT

HTTP/1.1 202 Accepted
Location: /api/v1/runs/7f1c2a9e-5b8d-4c1e-9a0b-2f6d3e4c5b6a
{ "runId": "7f1c2a9e-5b8d-4c1e-9a0b-2f6d3e4c5b6a", "status": "IN_PROGRESS",
  "partnerCode": "AMBIENT", "fileName": "catalog_2026-12-20.csv" }

GET /api/v1/runs/7f1c2a9e-5b8d-4c1e-9a0b-2f6d3e4c5b6a
{ "runId": "7f1c…", "status": "COMPLETED_WITH_REJECTS", "trigger": "UPLOAD",
  "counts": { "total": 120000, "valid": 118420, "rejected": 1580, "inserted": 2100,
              "updated": 9312, "unchanged": 107008, "deactivated": 0 },
  "rejectRatio": 1.32, "topReasons": [ { "code": "R-GTIN-CHECKDIGIT", "count": 911 },
                                       { "code": "R-PRICE-ABOVE-MRP", "count": 402 } ],
  "startedAt": "2026-12-20T09:14:03.120Z", "finishedAt": "2026-12-20T09:15:41.877Z" }

HTTP/1.1 409 Conflict    (application/problem+json)
{ "type": "https://catalog-sync/errors/run-in-progress", "title": "Run already in progress",
  "status": 409, "code": "RUN_IN_PROGRESS", "detail": "Partner AMBIENT has an active run",
  "activeRunId": "2b9d…", "correlationId": "c0ffee12…" }
```

# 16. Security

## 16.1 Authentication

- **People (operators, admins, viewers):** OAuth2 JWT bearer tokens issued by Amazon Cognito on AWS, or locally by the built-in token endpoint (`POST /api/v1/auth/token`, HS256, profiles local-fs and aws-dev). The service is a Spring Security resource server: it validates signature (JWKS), issuer, audience and expiry, and maps the `roles` claim (Cognito groups) to authorities. Tokens live 15 minutes.
- **Machines (partner systems, schedulers):** API keys in the `X-API-Key` header. Keys are 32 random bytes, shown once on creation, and stored only as SHA-256 hashes in `api_client` with role, partner scope, expiry and last-used time. Two keys per client can be active, so rotation needs no downtime: `POST /api/v1/api-clients/{clientId}/rotate` returns a new key and `previousKeyExpiresAt`. The previous key keeps working until then (rotation grace, `catalog-sync.retention.rotated-key-grace`, default 7 days) and is refused automatically afterwards with "This key was replaced by a key rotation and its grace period has ended; use the new key", for API calls and for token requests alike. Rotating again during the grace period retires the key before it at once. The client list shows `previousKeyExpiresAt` while a previous key is still valid, and every rotation and expiry is written to the AUDIT log.

## 16.2 Authorisation

Four roles: **VIEWER** (read), **OPERATOR** (read, upload, trigger, retry), **ADMIN** (everything, including approve/discard, partner configuration and API clients) and **PARTNER** (upload, dry run and resubmit for their own partner, read only their own products, runs and rejects, and download templates). Partner scoping is enforced in the service layer, not only in controllers, so every query a PARTNER makes carries their partner id. A role-by-endpoint test matrix checks every endpoint against every role.

## 16.3 Secrets management

- **One abstraction, chosen by configuration.** Code asks `SecretsProvider.get(name)` for a secret by its name, for example `catalog-sync/partners/FRESHMART`. Partner records hold only that name (`api_secret_ref`), never the value. `catalog-sync.secrets.provider` picks the implementation, and there is no silent fallback from one to the other:

  | Provider | Profiles | Where the value comes from |
  |---|---|---|
  | `AWS` | aws, aws-dev | AWS Secrets Manager through the AWS SDK v2 client, cached for 5 minutes so a rotated key is picked up without a restart. A missing secret is an empty result (the run is rejected with a clear message); any other AWS error is thrown, never masked. |
  | `LOCAL` | local-fs (laptop) | `catalog-sync.partner-secrets.<name>` or the environment variable `CATALOG_SYNC_SECRET_<NAME>` (upper case, other characters become `_`). Values live only in the shell, the IDE run configuration or a git-ignored `.env` file. |

- The startup log and `/actuator/info` name the active provider (never a value), so a reviewer can see which one is in use.
- **Database and SMTP credentials.** On AWS the ECS task definition injects them from Secrets Manager as environment variables (`secrets` → `valueFrom` the secret ARN), so they never appear in the image or in `application.yml`; RDS rotation is picked up when tasks are replaced. Locally they are plain environment variables (`DB_PASSWORD`).
- On AWS the ECS task role grants `secretsmanager:GetSecretValue` on `catalog-sync/*` only.
- No secret appears in `application.yml`, in Docker images, in logs or in Actuator output (`/actuator/env` is not exposed).
- Alternatives considered: Spring Cloud AWS config import (adds a dependency for what one SDK call does), Jasypt-encrypted properties (the decryption password becomes the new secret to manage), HashiCorp Vault (another server to run). All three fit behind `SecretsProvider` without changing callers.

## 16.4 Application and data protection

- TLS at the load balancer (ALB with ACM certificate on AWS); TLS required on database connections; S3, RDS and secrets encrypted at rest with KMS.
- Upload safety: size limit enforced while streaming, extension and content sniffing, file names never used as paths (stored under generated keys), no archives accepted.
- Input validation with Bean Validation on every request DTO; parameterised SQL only; CSV formula injection escaped in exports.
- Rate limits (Bucket4j, configurable): 60 requests per minute per client on upload, resubmit and manual trigger; dry runs 20 per partner per hour. Excess calls get 429 with a Retry-After header. AWS WAF adds a coarse limit in front on AWS.
- Security headers and CORS disabled by default (no browser client); CSRF not applicable to a stateless token API.
- Dependency scanning (OWASP Dependency-Check or GitHub Dependabot) and container image scanning in the build.
- Audit: who triggered, approved, discarded or retried each run is stored on the run; admin changes to partners and API clients are logged with the user id.
- Catalog data holds no personal data; partner contact emails are the only personal data and are visible to ADMIN only.

# 17. Observability

**Table 19. Custom metrics (Micrometer, exported to Prometheus or CloudWatch)**

| Metric | Type and tags | Used for |
|---|---|---|
| catalog_sync_runs_total | counter: partner, source, trigger, status | Run outcomes over time; failure-rate alarm |
| catalog_sync_run_duration_seconds | timer (histogram): partner, source | Nightly window and latency targets |
| catalog_sync_records_total | counter: partner, outcome (inserted, updated, unchanged, rejected, deactivated) | Throughput and change volume |
| catalog_sync_rejects_total | counter: partner, reason_code | Data-quality trends per partner |
| catalog_sync_lock_busy_total | counter: partner, trigger | Overlap attempts (409s and skipped schedules) |
| catalog_sync_outbox_pending | gauge | Alert delivery backlog |
| catalog_sync_last_success_timestamp | gauge: partner | Alarm when a partner has not synced for 26 hours |

- **Health:** liveness and readiness groups; readiness includes the database, object storage and the staging disk; SNS outage reports DEGRADED but stays ready, because alerts wait in the outbox.
- **Logs:** structured JSON (Spring Boot structured logging, ECS format) with `runId`, `partnerCode`, `correlationId` and `traceId` on every line, so one query shows a whole run. Raw row content is never logged.
- **Tracing:** Micrometer Tracing with an OTLP exporter (optional locally, AWS X-Ray or ADOT on AWS).
- **Alarms:** run failure, quarantine, partner not synced for 26 hours, outbox pending older than 15 minutes, DLQ depth above 0, p95 run duration over the nightly window, error rate of the API above 5%.
- **Dashboards:** a Grafana dashboard (local profile) with runs by status, records per minute, rejects by reason and partner, and lock contention.

# 18. Non-functional requirements and capacity

**Table 20. Non-functional requirements**

| Area | Target |
|---|---|
| Throughput | ≥ 2,000 records per second end to end (parse, validate, stage, promote) per instance with 2 vCPU and 4 GB |
| Nightly window | All 50 partners complete within 1 hour of 02:00 IST (target), and always before 05:00 IST |
| Upload response | result of a 10,000-row file in about 5 s (202 after 30 s); with sync-response=false p95 < 1 s to return 202 for a 5 MB file, excluding network transfer; dry run of 10,000 rows answered in < 5 s |
| Query APIs | p95 < 300 ms for product search by GTIN or SKU, < 800 ms for filtered searches, at 50 requests per second |
| Availability | 99.5% for the APIs (two instances, Multi-AZ database on AWS) |
| Durability | No accepted file lost (archived before processing); RPO 5 minutes, RTO 1 hour on AWS |
| Memory | Constant memory per run regardless of file size; heap 1.5 GB per instance |
| Correctness | No partial loads; no duplicate products; every rejected row traceable to file and row number |
| Maintainability | ≥ 80% line coverage on domain and application modules; architecture rules enforced by tests |

## 18.1 File limits

**Table 21. Limits per channel**

| Limit | Value | Reason |
|---|---|---|
| REST upload size | 5 MB | Short, predictable HTTP requests; dry runs can answer synchronously |
| S3 / folder file size | 10 MB | Room for wide rows (long descriptions) within the row limit |
| Rows per file | 10,000 | About 3 MB at 300 bytes per row, so the row limit is usually reached first; one file loads in seconds |
| Chunk sizes | 1,000 rows per processing chunk; 500 per promotion batch | Bounded memory; efficient JDBC batches |
| Row length | 64 KB | Protects the parser from broken quoting |
| Columns | 18 | The 17 template columns plus reject_ref; nothing else is accepted |
| API pages per run | 10,000 pages of 500 | Stops runaway pagination |

All limits are configuration properties. A partner with a catalog larger than 10,000 rows delivers full snapshots through the partner API (paged, no row limit) or sends PARTIAL files; raising the file limits is possible per partner after a performance test.

## 18.2 Sizing

- A canonical row averages about 300 bytes, so a 10,000-row file is about 3 MB of CSV and about 6 MB in staging. At the target of 2,000 records per second, one file takes about 5 seconds to validate and promote.
- Five million active products (50 partners × about 100,000) need about 5 GB of table and index space; with price history, rejects (90 days) and run history, a 50 GB database volume leaves several years of headroom.
- Nightly estimate: a full API snapshot of an average partner (100,000 items, 200 pages) takes about 1 minute; a large one (500,000 items) about 5 minutes. With 4 partners in parallel per instance and 2 instances, all 50 partners finish well inside the 1-hour target, even if every partner sent a full snapshot.
- Work per run is chunked (1,000 rows) with a bounded queue of 4 chunks, so a run uses tens of MB of heap whatever the size of the input, including large API snapshots.
- The product table is the hot spot at 5 million rows: lookups by (partner_id, gtin) use the unique index, so each promotion chunk costs one indexed SELECT plus batched writes, independent of table size.
- JDBC batching uses `rewriteBatchedStatements=true` and batches of 500, which is the main lever for MySQL write throughput.

## 18.3 Scaling path

1. Vertical: more parallel partners per instance (executor size) and larger batches.
2. Horizontal: add instances. Locks are per partner, so instances share partners automatically.
3. Inside one large API partner: fetch and validate pages in parallel within the run (Spring Integration executor channel), still under one lock.
4. Multi-part file sets with a manifest, so file-based partners can send full snapshots larger than 10,000 rows (future scope).
5. Beyond that: move promotion to Spring Batch partitioning, or switch S3 discovery to S3 event notifications through SQS for near-real-time ingestion.

## 18.4 Test data and performance tests

A test data generator (a small CLI in the repository) creates CSV files of 1,000 and 10,000 rows (and over-limit files of 10,001 rows and 10.1 MB), API page sets (served by the partner API stub) for 100,000 and 500,000 items, and a database seed of 5 million products across 50 partners. Files use valid GTINs and injects a chosen mix of errors: invalid check digits, negative and above-MRP prices, missing fields, identical and conflicting duplicates, malformed rows. It also produces a "next day" file with 5% price changes, 1% new and 1% missing products to exercise upsert and deactivation. Each scenario has an expected-results file, so tests assert exact counts.

**Table 22. Performance test plan**

| Scenario | Input | Pass criteria |
|---|---|---|
| Maximum file | 10,000 rows, 2% errors, against a catalog seeded with 5 M products | ≤ 10 s end to end; counts exactly as expected |
| Next-day delta | 10,000 rows, 5% changed, 1% new, 1% missing (FULL feed) | Only changed rows updated; 100 deactivated |
| Over the limits | 10,001 rows; 10.1 MB file; 5.1 MB upload | F-ROWS / F-SIZE / 400, nothing processed |
| Large API snapshot | 500,000 items (1,000 pages) from the partner API stub | ≤ 6 min; heap stays under 1.5 GB |
| Full nightly | 50 partners: 40 file partners × 10,000 rows + 10 API partners × 100,000 items, 2 instances | All complete ≤ 1 h; no lock conflicts across partners |
| Query load | 50 requests/s product search on 5 M products | p95 < 300 ms by GTIN or SKU |
| Overlap | 20 concurrent triggers for one partner | Exactly one run; 19 × 409 |
| API source | 2,000 pages from a stub with 2% 503s and some 429s | Completes with retries; no duplicate records |

Results (times, records per second, memory) will be published in the repository README with the hardware used, so the limits above are backed by measurements rather than estimates.

# 19. Testing strategy

**Table 23. Test levels**

| Level | Tools | What is covered |
|---|---|---|
| Unit | JUnit 5, AssertJ, Mockito | Every validation rule (parameterised valid and invalid cases), GTIN check digit, normalisation, record hash, canonical header check, run state machine, threshold and guard calculations, retry classification |
| Web slice | @WebMvcTest, Spring Security Test | Request validation, Problem Details, pagination, the role-by-endpoint authorisation matrix, API-key filter |
| Persistence | @DataJpaTest / JDBC tests on a local MySQL | Flyway migrations, upsert classification, unique keys, duplicate detection in staging, cleanup queries |
| Integration flow | Spring Integration test support, local MySQL | Each channel end to end into the common flow; error channel routing |
| External systems | Partner API stub and a mocked HTTP client; mocked AWS SDK clients; log mail delivery | Pagination, 429/5xx retries, timeouts; S3 listing and archive; outbox to SNS to SQS to email |
| Concurrency | Two application contexts on one MySQL; Awaitility | Scheduled and manual runs of one partner never overlap; parallel partners do; stale-run recovery |
| Architecture | ArchUnit | Layer dependencies, no framework code in domain, no controller using a repository |
| Contract | Generated OpenAPI checked into docs/ and diffed in the build | No accidental breaking API change in v1 |
| Performance | Data generator + timed runs | Section 18.4 |

**How to run them.** `mvn verify -Pfast` runs the unit tests (no database). `mvn verify` also runs the end-to-end tests on a locally installed MySQL (no Docker): `IT_DB_URL`, `IT_DB_USER` and `IT_DB_PASSWORD` point at an empty schema (`catalog_sync_it`), which the test cleans and migrates first. The 11 scenarios include including the shared-folder flow with rejects (processed/) and a refused header (error/).

**Quality gates:** the Maven build fails below 80% line coverage on domain and application modules (JaCoCo), on any ArchUnit violation and on any known critical CVE.

### Key acceptance scenarios

1. Price change: a product loaded at ₹1,000 arrives next day at ₹900; the product is updated, one price-history row is written, and the run shows updated = 1.
2. Unchanged file content in a new file: all rows unchanged, no product writes, run SUCCEEDED.
3. Same file sent twice: second upload returns 409 DUPLICATE_FILE with the original run id.
4. File with 40% bad rows: run QUARANTINED; product table unchanged; approve promotes the 60%.
5. Full feed missing 30% of products: deactivation guard quarantines the run.
6. Upload while the nightly run is active for the same partner: 409 RUN_IN_PROGRESS.
7. Partner API returns 503 five times (stub with `PARTNER_API_STUB_FAIL_STATUS=503`): run FAILED, outbox alert, email written to `data/mail`, automatic retry scheduled.
8. Instance killed mid-promotion: run marked ABANDONED; retry completes with correct counts.
9. A PARTNER key requests another partner's run: 404 (no information leak).
10. Rejects export opened in a spreadsheet shows one line per rejected row: row number, the values as sent, what is wrong and how to fix it.
11. A file of 10,001 rows is rejected with F-ROWS and a 5.1 MB upload with 400; nothing is processed.
12. The 61st upload in a minute from one client gets 429 with Retry-After.
13. Dry run of a file with errors: 200 with the expected counts, status VALIDATED, product table unchanged; the same file then loads normally.
14. Resubmission of 300 fixed rows with their reject_ref: rows loaded, 300 original rejects RESOLVED, no deactivation even for a FULL-feed partner; a reused reject_ref is rejected with R-REJECT-REF.
15. Every loaded run produces exactly one RUN_SUMMARY email per contact with summaries enabled, written to `data/mail`; REJECTS_ONLY sends nothing for a clean run.
16. Template endpoints return the canonical header; the rules JSON lists every reason code in the database.

# 20. Deployment and configuration

## 20.1 Local environment (laptop, no Docker)

The company laptop cannot run Docker, so locally the service is a plain Java process with the `local-fs` profile against a MySQL installed on the laptop. Every AWS service sits behind a port, so the profile picks the local adapter with no code change.

**Figure 10. Local deployment (laptop, no Docker)**

```mermaid
flowchart LR
  user(["Operator / Partner<br/>Postman, Swagger UI"]) --> app
  subgraph HOST["Developer laptop · java -jar · profile local-fs"]
    app["catalog-sync-service<br/>Java 21 · Boot 4.2 · :8080 (and :8081 for the lock demo)"]
    app -->|JDBC| mysql[("MySQL (installed locally)")]
    app --> fs[/"data/storage · data/inbound/&lt;PARTNER&gt;"/]
    app --> mail[/"data/mail (emails, LOG delivery)"/]
    app -->|"HTTP, X-API-Key"| stub["Built-in partner API stub<br/>/stub/partners/FRESHMART"]
  end
```

**Table 24. Local equivalents**

| Concern | Laptop (profile local-fs) |
|---|---|
| Database | Local MySQL 8.x (5.7 also works); `scripts/local/create-database.sql` creates `catalog_sync`, `catalog_sync_it` and the `catalog` user. Flyway creates the tables at startup |
| Files and shared folder | `data/storage` (raw archive, S3 channel under `data/storage/inbound/<PARTNER>`) and `data/inbound/<PARTNER>` (shared folder) |
| Secrets | `LOCAL` secrets provider: configuration or environment variables |
| Alerts | In-process publisher |
| Email | `EMAIL_DELIVERY=LOG`: each email is logged and saved to `data/mail` (`EMAIL_DELIVERY=SMTP` with `SMTP_HOST` for a real SMTP server) |
| Login | API keys, or a JWT from the built-in `POST /api/v1/auth/token` |
| Partner API | Built-in stub at `/stub/partners/{code}/products` (profiles local-fs and aws-dev only), checked with the partner key from the secrets provider; `PARTNER_API_STUB_FAIL_STATUS=503` simulates an outage |
| Two instances (lock demo) | Two `java -jar` processes on ports 8080 and 8081 against the same MySQL |
| Run | `scripts/local/run-local.ps1` (Windows) or `run-local.sh`, using the Maven wrapper; no Maven install needed |
| End-to-end tests | `IT_DB_URL` pointing at `catalog_sync_it` on the local MySQL |

The `aws-dev` profile runs the same laptop app against a real AWS account (S3, SNS/SQS, Secrets Manager) while MySQL stays local.

## 20.2 AWS target deployment

**Figure 11. AWS target deployment (ap-south-1)**

```mermaid
flowchart LR
  users(["Operators / Partners"]) --> alb
  subgraph AWS["AWS ap-south-1 · VPC across 2 AZs"]
    alb["ALB (HTTPS) + WAF"] --> ecs["ECS Fargate<br/>catalog-sync × 2 tasks<br/>IAM task role"]
    ecs --> rds[("RDS MySQL 8.4 Multi-AZ")]
    ecs -->|VPC endpoint| s3[/"S3: inbound · raw · exports"/]
    ecs --> sns{{"SNS → SQS + DLQ"}}
    ecs --> ses["Amazon SES"]
    ecs --> sm["Secrets Manager"]
    ecs -.->|JWKS| cog["Cognito"]
    ecs --> cw["CloudWatch"]
    ecs --> efs[/"EFS (shared folder)"/]
    ecs --> nat["NAT gateway"]
  end
  nat --> papi(["Partner REST APIs"])
```

<sub>Rendered image: [images/11-deploy-aws.png](images/11-deploy-aws.png)</sub>

On AWS the same container image runs on ECS Fargate (two tasks across two availability zones) behind an ALB with AWS WAF. RDS MySQL is Multi-AZ with automated backups and point-in-time recovery. S3 is reached through a VPC gateway endpoint. Secrets Manager rotates the database credentials, SES sends email, Cognito issues JWTs and CloudWatch holds logs, metrics and alarms. Infrastructure would be described in Terraform or AWS CDK; that is future work (section 22).

## 20.3 Configuration

All settings live under `catalog-sync.*` and bind to one immutable, **validated** configuration class (`CatalogSyncProperties`, a Java record with `@Validated`). Every default sits next to its setting (`@DefaultValue`), so setting one key never resets its neighbours. Spring Boot checks every constraint while it binds the properties, before any bean is created, and a wrong value stops the application with the property name and the reason:

```
APPLICATION FAILED TO START
Binding to target com.company.catalogsync.config.CatalogSyncProperties failed:
    Property: catalog-sync.defaults.rejectThresholdPct   Value: "120"   Reason: must be less than or equal to 100
    Property: catalog-sync.schedule.nightlyCronValid     Value: "false" Reason: nightly-cron must be a valid 6-field Spring cron expression
```

**Table 24a. What is validated at startup**

| Setting | Rule |
|---|---|
| market.country / currency / timezone | ISO 3166 two letters / ISO 4217 three letters / a valid zone id |
| schedule.nightly-cron | A valid Spring cron expression |
| limits.* | upload-max and file-max > 0 and upload-max ≤ file-max; max-rows 1 to 1,000,000; chunk and batch sizes ≥ 1 |
| defaults.reject-threshold-pct, deactivation-guard-pct | 0 to 100 |
| rate-limits.* , parallel-partners | ≥ 1; parallel partners at most 32 |
| lock.at-least-for / at-most-for | at-least-for shorter than at-most-for |
| retention.* | Every period positive |
| validation.* | Non-empty lists, GST rates 0 to 100, max-price > 0, max-days-ahead 0 to 3,650 |
| notifications.* | Valid email addresses; publisher SNS needs a topic ARN and a queue URL |
| Cross-checks | secrets.provider=AWS, notifications.publisher=SNS and storage.type=S3 each need aws.enabled=true |
| partner-api.* | Timeouts set; 1 to 20 attempts; initial backoff ≤ max backoff |

Per-partner settings changed through the API (`PUT /partners/{code}`) are validated by Bean Validation on the request body, so the same limits apply.

```yaml
spring:
  profiles.active: local                  # local | local-fs | aws
  threads.virtual.enabled: true
  servlet.multipart: { max-file-size: 5MB, max-request-size: 6MB }
catalog-sync:
  market: { country: IN, currency: INR, timezone: Asia/Kolkata }
  schedule:
    nightly-cron: "0 0 2 * * *"
  folder: { mode: SCHEDULED, poll-interval: 30s, stable-for: 10s }   # SCHEDULED | POLLING
  limits: { upload-max: 5MB, file-max: 10MB, max-rows: 10000, chunk-size: 1000, promote-batch: 500 }
  rate-limits: { per-client-per-minute: 60, dry-runs-per-partner-per-hour: 20 }
  defaults: { reject-threshold-pct: 25, deactivation-guard-pct: 20 }
  lock: { at-most-for: 2h, at-least-for: 1m }
  retention: { rejects: 90d, staging: 7d, inactive: 180d, runs: 365d, raw: 400d }
  validation:
    gst-rates: [0, 0.25, 3, 5, 18, 40]
    max-price: 10000000.00
    earliest-date: 2000-01-01
    max-days-ahead: 365
  notifications: { publisher: IN_PROCESS, ops-email: ops@company.example, email-delivery: SMTP }   # SMTP | LOG
  secrets: { provider: LOCAL }            # LOCAL | AWS
  storage: { type: FILESYSTEM }           # FILESYSTEM | S3
```

## 20.4 Repository layout

```
catalog-sync-service/
├── src/main/java/com/company/catalogsync/
│     api · application · domain · integration · infrastructure · config
├── src/main/resources/   application*.yml · db/migration/
├── src/test/java/...                    unit, slice, integration, ArchUnit tests
├── scripts/              local/ (run on the laptop) · aws/ (test account setup)
├── tools/test-data-generator/           CSV generator with error injection
├── docs/                 design.docx · adr/ · openapi.yaml · sample-files/
├── Dockerfile                           AWS deployment image only: multi-stage, layered jar, non-root user
└── README.md                            run, test, demo and performance results
```

# 21. Risks and mitigations

**Table 25. Risk register**

| Risk | Impact | Likelihood | Mitigation |
|---|---|---|---|
| Company laptop cannot install Docker | High | Medium | No Docker anywhere locally (20.1): local MySQL, local-fs profile, log email delivery, partner API stub; end-to-end tests on local MySQL |
| Partner sends a broken or truncated file | High | High | Reject threshold and deactivation guard quarantine; nothing promoted until approved |
| Partner format changes without notice | Medium | Medium | Strict header check rejects the file with F-HEADER and tells the partner to use the template; no per-partner mapping to maintain |
| A partner's full catalog exceeds the 10,000-row file limit | Medium | High | Full snapshots via the partner API, or PARTIAL files with DISCONTINUED rows; multi-part file sets as future scope |
| Nightly runs exceed the window as partners grow | Medium | Low | Measured limits; parallel partners; parallel pages within a run; Spring Batch as next step |
| Lock held by a crashed instance | Medium | Low | lockAtMostFor with keep-alive; stale-run recovery |
| Alerts lost when SNS is down | High | Low | Transactional outbox with retry and stuck-outbox alarm |
| Rules too strict, rejecting acceptable data | Medium | Medium | Rules and lists are configuration; reject trends per reason code reviewed with partners |
| GST or legal rules change | Low | Medium | GST list and price ceiling in configuration; MRP rule isolated in one validator |
| Timeline: about two weeks of build time after review | High | Medium | Phased plan (section 23) delivering a working vertical slice first; future items clearly separated |

# 22. Future scope

- Multiple markets: country on partner and product, GLN and target market, per-market tax and price rules.
- Multi-part file sets with a manifest, so a file-based full snapshot can exceed 10,000 rows.
- Event-driven S3 ingestion through S3 event notifications to SQS instead of nightly listing.
- A partner self-service portal: upload, run status and reject download.
- Data-quality rules beyond validity: price-change anomaly warnings (for example a drop of more than 70%), image URL reachability, brand and category normalisation.
- Publishing catalog change events (product created, updated, deactivated) to downstream systems.
- Spring Batch partitioning for very large partners.
- Infrastructure as code (Terraform or CDK) and a CI/CD pipeline with container scanning and automated deployment.
- Partner-specific approval workflows for quarantined runs, with comments.

# 23. Delivery plan

After the design review, the build is planned as vertical slices so that a working end-to-end path exists early and every later slice adds to it. Each slice ends with tests and a demo.

**Table 26. Implementation phases**

| Phase | Scope | Outcome |
|---|---|---|
| 1. Foundation | Project skeleton, modules, Flyway baseline, local run without Docker (local MySQL, local-fs profile), security, OpenAPI, Actuator | Service starts with one command; secured empty APIs |
| 2. Upload slice | Upload channel, common flow, file guard, parsing, canonical header check, validation rules, staging, rejects, promotion, run history, query APIs, template and rules endpoints, dry run | Upload or dry-run a file, see products, runs and rejects end to end |
| 3. Scheduled channels | Partner API source with retry, S3 source, folder scanner (scheduled and polling modes), nightly scheduler, ShedLock, 409 behaviour | All channels through one flow; no overlapping runs |
| 4. Reliability and supplier loop | Quarantine and approve/discard, deactivation and guard, outbox, SNS/SQS, email, run summary and partner contacts, resubmission of fixed rejects, stale-run recovery, retry endpoint, housekeeping jobs | Failures alert and recover; suppliers get summaries and can resend fixed rows |
| 5. Hardening | Test data generator, performance runs, coverage gates, ArchUnit, README, demo script, final design updates | Code on GitHub with measured results, ready for the final review |

# Appendix A. Glossary

| Term | Meaning |
|---|---|
| GTIN | Global Trade Item Number (GS1). This catalog accepts only the 12-digit form (GTIN-12), digits 0-9, with a valid check digit; unique within each partner (two partners may sell the same GTIN). |
| MRP | Maximum Retail Price, inclusive of all taxes, printed on packaged goods in India. Selling price may not exceed it. |
| HSN | Harmonised System of Nomenclature code used for GST classification in India. |
| Full feed / partial feed | A full feed is the partner's complete catalog; a partial feed contains only new or changed products. |
| Staging | Temporary table holding validated records of a run until promotion. |
| Promotion | Moving staged records into the product table (insert, update or skip unchanged). |
| Quarantine | A run held for admin review because too many rows failed or too many products would be deactivated. |
| Outbox | A table of events written in the same transaction as the business change, published afterwards. |
| ShedLock | Library that uses a database table to ensure a scheduled task runs on only one instance at a time. |

# Appendix B. Sample input and rejects

### Sample canonical CSV

```
gtin,partner_sku,product_name,brand,category,description,mrp,price,currency,gst_rate,hsn_code,unit_of_measure,net_quantity,image_url,status,launch_date,discontinue_date
901234567898,AMB-TV-55-X1,"Ambient 55"" 4K Smart TV",Ambient,ELEC-TV,,54999.00,48999.00,INR,18,852872,EA,1,,ACTIVE,,
901234567899,AMB-TV-43-X1,Ambient 43 inch TV,Ambient,ELEC-TV,,32999.00,29999.00,INR,18,852872,EA,1,,ACTIVE,,
006381333935,STB-PEN-01,Stabilo Pen 10 pack,Stabilo,STAT-PEN,,250.00,-10.00,INR,18,9608,PACK,10,,ACTIVE,,
901234567898,AMB-TV-55-X1,"Ambient 55"" 4K Smart TV",Ambient,ELEC-TV,,54999.00,48999.00,INR,18,852872,EA,1,,ACTIVE,,
,AMB-SB-01,Ambient Soundbar,Ambient,ELEC-AUD,,9999.00,10999.00,INR,18,851822,EA,1,,ACTIVE,,
```

### Resulting rejects export

```
row_number,reject_ref,gtin,partner_sku,...all template columns...,error_description,how_to_fix
3,3f2a…,901234567899,AMB-TV-43-X1,...,gtin: GTIN check digit does not match (GS1 mod-10) - gtin 901234567899: check digit should be 8 [R-GTIN-CHECKDIGIT],Correct the GTIN; the last digit is wrong
4,9b11…,006381333935,STB-PEN-01,...,price: Price is zero or negative - price -10.00 must be greater than 0 [R-PRICE-NONPOSITIVE],Send a price greater than 0
5,c07e…,901234567898,AMB-TV-55-X1,...,gtin: Same GTIN appears again in the file with identical content - gtin 901234567898 repeats row 2 with identical content [R-DUP-IN-FILE],Remove the repeated row
6,51d4…,,AMB-SB-01,...,gtin: Required value missing or blank - gtin is required [R-REQUIRED]; price: Selling price is greater than MRP - price 10999.00 exceeds mrp 9999.00 [R-PRICE-ABOVE-MRP],1) Fill in every required column 2) Selling price may not exceed MRP
```

Row numbers count the header as row 1, matching what the partner sees in a spreadsheet. Row 2 is loaded; four rows are rejected, so the reject ratio is 80% and this sample file would be quarantined under the default threshold. A dry run of the same file returns this report without loading anything. To resubmit, the supplier fixes rows 3, 4 and 6 in this export (row 5 is a true duplicate and can be deleted) and uploads it with resubmitOf.

# Appendix C. GTIN check digit

The catalog accepts exactly 12 digits (0-9). GS1 mod-10 algorithm on those 12 digits:

1. Take the first 11 digits (all but the check digit).
2. From the right, multiply digits alternately by 3 and 1 (the rightmost of the 11 gets 3), which is the same as giving positions 1, 3, 5 … 11 (from the left) weight 3.
3. Sum the products. The check digit is (10 − (sum mod 10)) mod 10.
4. The GTIN is valid if this equals the 12th digit.

```java
static boolean isValidGtin(String gtin) {
    if (gtin == null || !gtin.matches("\\d{12}")) return false;   // exactly 12 ASCII digits
    int sum = 0;
    for (int i = 0; i < 11; i++) {
        int digit = gtin.charAt(i) - '0';
        sum += (i % 2 == 0) ? digit * 3 : digit;   // positions 1, 3, 5 ... weigh 3
    }
    int check = (10 - (sum % 10)) % 10;
    return check == gtin.charAt(11) - '0';
}
```

Example: 90123456789**8** is valid. 90123456789**9** fails with R-GTIN-CHECKDIGIT (the expected check digit is 8). 8901234567890 (13 digits) fails with R-GTIN-FORMAT.
