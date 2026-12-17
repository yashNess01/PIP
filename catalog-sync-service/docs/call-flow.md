# Catalog Sync Service: Call Flows

[Technical specification](technical-specification.md) · [High-level architecture](high-level-architecture.md) · [Call flows](call-flow.md) · [ER diagram](er-diagram.md)

Version 1.4 · December 2026

## 1. Common Spring Integration flow

Every channel feeds the same `ingestChannel`. A dry run stops after validation with status VALIDATED; a load either promotes the staged records or quarantines the file when too many rows are rejected.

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
  thr -->|no| quar["upload: file refused, back to the uploader<br/>automatic feed: QUARANTINED, admin decides"]
  promo & quar & validated --> fin["Finalise run<br/>status · counts · unlock · outbox events"]
```
<sub>Rendered image: [images/03-si-flow.png](images/03-si-flow.png)</sub>

## 2. Nightly scheduled run (partner API, S3, shared folder)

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

## 3. On-demand upload, dry run and resubmission

| Call | Purpose | Result |
|---|---|---|
| `POST /api/v1/ingestions/uploads` | Load a file | 200 with the result, 422 file refused, 202 when it takes longer than `uploads.sync-timeout`, or 409 DUPLICATE_FILE / RUN_IN_PROGRESS |
| `POST /api/v1/ingestions/uploads?mode=validate` | Dry run, nothing loaded | 200 summary (≤ 5 MB) or 202; run ends VALIDATED |
| `POST /api/v1/ingestions/uploads?resubmitOf={runId}` | Resend only the fixed rejects (rows keep `reject_ref`) | 200 or 202; RESUBMIT run linked by parent_run_id; fixed rejects marked RESOLVED |
| `GET /api/v1/runs/{runId}` | Run status and counts | 200 |
| `GET /api/v1/runs/{runId}/rejects/export` | Rejected-rows file: one line per row, `row_number`, `reject_ref`, template columns, `error_description`, `how_to_fix` | 200 text/csv |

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

## 4. Failure, alerting and supplier run summary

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

## 5. Run states

```mermaid
stateDiagram-v2
  [*] --> IN_PROGRESS: run row created
  IN_PROGRESS --> SKIPPED_DUPLICATE: same SHA-256 already processed
  IN_PROGRESS --> REJECTED_FILE: file-level rule failed
  IN_PROGRESS --> VALIDATED: dry run finished
  IN_PROGRESS --> QUARANTINED: deactivation guard exceeded, or reject ratio of an automatic feed
  IN_PROGRESS --> SUCCEEDED: promoted, 0 rejects
  IN_PROGRESS --> COMPLETED_WITH_REJECTS: promoted, some rejects
  IN_PROGRESS --> FAILED: technical error after retries / abandoned
  QUARANTINED --> SUCCEEDED: approve (ADMIN) or confirm (uploader)
  QUARANTINED --> COMPLETED_WITH_REJECTS: approve (ADMIN) or confirm (uploader)
  QUARANTINED --> DISCARDED: discard (ADMIN) or cancel (uploader)
  FAILED --> [*]: retry creates a new run
  SUCCEEDED --> [*]
  COMPLETED_WITH_REJECTS --> [*]
  SKIPPED_DUPLICATE --> [*]
  REJECTED_FILE --> [*]
  DISCARDED --> [*]
  VALIDATED --> [*]
```
<sub>Rendered image: [images/08-state.png](images/08-state.png)</sub>
