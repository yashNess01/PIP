# 1,000,000-row test files (STABILO)

| File | Rows | Size | Expected result |
|---|---|---|---|
| `stabilo_1M_all_valid.csv` | 1,000,000, all valid | 142 MB | 1st upload: SUCCEEDED, 1,000,000 new. Again (same file): refused as duplicate file (409 `DUPLICATE_FILE`) |
| `stabilo_1M_1000_wrong.csv` | 1,000,000, 1,000 with price above MRP | 142 MB | after the first file: COMPLETED_WITH_REJECTS, 999,000 unchanged, 1,000 rejected `R-PRICE-ABOVE-MRP` (0.1%, under the threshold). The email has the rejects CSV attached (it is under 20,000 rows) |

Both checked with the real validation rules: the first has 0 rejects, the second exactly 1,000 `R-PRICE-ABOVE-MRP`.
GTINs start with `907` and SKUs with `M1-STB-`, so they never clash with the demo products. STABILO is PARTIAL,
so nothing is switched off.

The two files are here zipped (14 MB each). Unzip them first (right-click > Extract All). The unzipped CSV files are
kept out of Git (over 100 MB). Or make them again with Python 3:

    python make_million_rows.py                    # stabilo_1M_all_valid.csv
    python make_million_rows.py 1000000 1000       # stabilo_1M_1000_wrong.csv

## How to test

1. Rebuild and restart the application (the limits are in `application.yml`).
2. Postman: `2. Ingestion / Upload` with the STABILO key, file `stabilo_1M_all_valid.csv`. After 30 s you get
   **202** with a `runId` (the file keeps loading in the background).
3. Follow it: `GET /api/v1/runs/{runId}` until the status is `SUCCEEDED`.
4. Check in MySQL:

        SELECT status, total_count, inserted_count, rejected_count, TIMESTAMPDIFF(SECOND, started_at, finished_at) AS seconds
        FROM sync_run ORDER BY id DESC LIMIT 1;
        SELECT COUNT(*) FROM product WHERE gtin LIKE '907%';     -- 1000000

5. Upload `stabilo_1M_1000_wrong.csv` the same way: 1,000 rejected, the rest unchanged.

## Remove the test products afterwards

They stay in the catalog. To remove them (in slices, so it does not lock the table for long), run this until it says
0 rows affected:

    DELETE FROM product WHERE partner_id = (SELECT id FROM partner WHERE code = 'STABILO')
      AND gtin LIKE '907%' LIMIT 50000;
