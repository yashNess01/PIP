# Upload test files (partner ZUDIO)

Every file follows the one catalog template (17 columns) and uses 12-digit GTINs of the `905555000xxx` range,
which no other sample uses. Results below were checked on 14 Dec 2026 against a fresh database (MySQL 5.7,
profile `local-fs`) with ZUDIO created through the API as `PARTIAL` + `UPLOAD`:

```bash
curl -X POST -H 'X-API-Key: local-admin-key' -H 'Content-Type: application/json' http://localhost:8080/api/v1/partners \
  -d '{"code":"ZUDIO","name":"Zudio","feedType":"PARTIAL","sourceType":"UPLOAD"}'
```

Upload: `POST /api/v1/ingestions/uploads?partnerCode=ZUDIO` (form field `file`); add `&mode=validate` for a dry run
(nothing is loaded, the answer comes back at once). Upload them in the order below.

| File | What it tests | Load result | Dry run (`mode=validate`) |
|---|---|---|---|
| `01_valid_5_rows.csv` | 5 valid rows | SUCCEEDED: 5 inserted | VALIDATED, 5 valid |
| `01_valid_5_rows.csv` again | same file twice | HTTP 409 `DUPLICATE_FILE` | warning only |
| `02_rejected_5_rows.csv` | 5 rows, each with a different reason: R-GTIN-CHECKDIGIT, R-PRICE-ABOVE-MRP, R-CURRENCY, R-CATEGORY, R-DATE-ORDER | QUARANTINED, F-THRESHOLD (100% rejected > 25%); an ADMIN approves or discards it | VALIDATED, 5 rejected with their reasons |
| `../ambient_full_valid_and_rejects.csv` | valid + rejected mixed (8 + 2 = 20%, under the threshold) | COMPLETED_WITH_REJECTS | VALIDATED |
| `03_empty_header_only.csv` | header, no rows | REJECTED_FILE, F-EMPTY | same |
| `04_empty_0_bytes.csv` | 0-byte file | HTTP 400 `EMPTY_FILE` (refused before a run is created) | same |
| `05_null_and_blank_values.csv` | blank cells, the text NULL/null, one fully empty row | QUARANTINED (all 6 rejected) | R-REQUIRED for blank required fields (row 7 lists all 7), R-GTIN-FORMAT for `NULL`, R-PRICE-FORMAT for `null` |
| `06_bad_header.csv` | partner's own column names | REJECTED_FILE, F-HEADER (lists each wrong and missing column) | same |
| `07_duplicates_in_file.csv` | same GTIN twice: identical row, and different content | COMPLETED_WITH_REJECTS: 10 inserted, R-DUP-IN-FILE row 3, R-DUP-CONFLICT rows 4-5 (3 of 13 = 23%) | VALIDATED |
| `08_price_change_and_discontinue.csv` | after 01: two new prices, one DISCONTINUED, two unchanged | SUCCEEDED: 3 updated, 2 unchanged; price history written | VALIDATED |
| `09_not_a_csv.txt` | wrong file type | HTTP 400 `INVALID_FILE_TYPE` (refused before a run is created) | same |
| `10_over_5mb.csv` | correct CSV with 9,000 valid rows, 5.1 MB | Since the upload limit is 200 MB this file is accepted (the old limit was 5 MB). To see HTTP 400 `FILE_TOO_LARGE`, upload a file over 200 MB | same |

Notes
- Blank cells count as missing. The text `NULL` is not treated as missing: it fails the format check of numeric and
  GTIN fields, but in a free-text field (name, description) it would be loaded as the word NULL.
- If ZUDIO is a `FULL` feed, every upload is the whole catalog: products missing from the file are deactivated, and a
  file that would deactivate more than 20% of active products is QUARANTINED with F-DEACT-GUARD. Use `PARTIAL` for these
  tests (`PUT /api/v1/partners/ZUDIO` with `{"feedType":"PARTIAL","version":<current>}`).
- Row numbers in rejects count the header as row 1.

## Where files go

| Channel | Where the file comes from | When it is read | After the run |
|---|---|---|---|
| REST upload | the HTTP request (no shared folder) | at once | archived untouched under `data/storage/raw/<PARTNER>/yyyy/MM/dd/<runId>_<file>` |
| Shared folder (sourceType FOLDER) | `data/inbound/<PARTNER>/` (`FOLDER_ROOT`), created by `POST /partners` | nightly cron 02:00 IST, `POST /api/v1/runs {"partnerCode":...}` on demand, or every 15 s with `run-local.ps1 -Polling` (FOLDER_MODE=POLLING) | moved to `processed/` or `error/` with a timestamp, and archived like an upload |
| S3 (sourceType S3) | locally `data/storage/inbound/<PARTNER>/` | nightly cron or `POST /runs` | archived |

Only `*.csv` files are picked up from the folder (hidden and `*.tmp` files are ignored), and only after the file has
not changed for 10 s (5 s with -Polling), so a file still being copied is not read half-written.

Folder test: create a FOLDER partner (`"sourceType":"FOLDER"`), copy `01_valid_5_rows.csv` into
`data/inbound/<CODE>/`, then `POST /api/v1/runs {"partnerCode":"<CODE>"}`: SUCCEEDED, 5 inserted, file in `processed/`.
