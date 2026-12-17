# Catalog Sync Service: High-Level Architecture

[Technical specification](technical-specification.md) · [High-level architecture](high-level-architecture.md) · [Call flows](call-flow.md) · [ER diagram](er-diagram.md)

Version 1.4 · December 2026

## 1. System context

Who and what the service talks to.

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

## 2. High-level architecture

One deployable Spring Boot service in a ports-and-adapters style. Channel adapters only discover input; everything after that (file checks, archive, parse, validate, stage, promote, audit) is one shared Spring Integration flow. Every platform service sits behind a port, so the same code runs on AWS and on a laptop.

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

### Scheduling

| Channel | When it runs |
|---|---|
| Partner REST API pull | Nightly cron 02:00 IST; manual trigger |
| Amazon S3 | Nightly cron 02:00 IST; manual trigger |
| Shared folder | Nightly cron 02:00 IST; manual trigger; optional polling every 30 s (`catalog-sync.folder.mode=POLLING`) |
| REST upload, dry run, resubmit | On demand |
| Manual trigger | On demand (`POST /api/v1/runs`) |

All scheduled and manual runs of one partner share one ShedLock lock (`catalog-sync:{partnerCode}`), so they never overlap; a busy trigger gets HTTP 409. Dry runs take no lock because they never write products.

## 3. AWS target and local equivalent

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

## 4. Modules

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

## 5. Deployment

### Local (laptop, no Docker)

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
<sub>Rendered image: [images/10-deploy-local.png](images/10-deploy-local.png)</sub>

### AWS target (ap-south-1)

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
