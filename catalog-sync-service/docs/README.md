# Catalog Sync Service: design docs (v1.5)

| Document | What it contains |
|---|---|
| [technical-specification.md](technical-specification.md) | Full technical specification: requirements, architecture, ingestion flow, validation rules and reason codes, run lifecycle, locking, reliability, notifications, data model and DDL, API spec, security, observability, NFRs, testing, deployment, risks, delivery plan |
| [high-level-architecture.md](high-level-architecture.md) | System context, high-level architecture, scheduling, AWS vs local mapping, modules, deployment |
| [call-flow.md](call-flow.md) | Spring Integration flow, nightly run, upload / dry run / resubmit, failure and alerting, run states |
| [er-diagram.md](er-diagram.md) | ER diagram and table reference |
| [review-1-demo-script.md](review-1-demo-script.md) | Review 1 demo script: talking points, exact steps and commands, expected output, likely questions |
| [enum-reference.md](enum-reference.md) | Every enum: use case, values, where it is stored, run status transitions |
| [aws-setup-guide.md](aws-setup-guide.md) | Step-by-step setup of a real AWS account for the aws-dev profile, costs, teardown |
| [images/](images/) | PNG versions of every diagram |

Diagrams are Mermaid and render directly on GitHub.
