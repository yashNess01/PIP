-- =====================================================================================
-- Reason code catalogue. Codes are stable identifiers used by the rules; the texts are
-- what partners see in the rejects export, the rules download and the summary email.
-- Edit texts freely. If you rename a code, also rename it in enums/ReasonCode.java.
-- Safe to run again: a code that already exists is left as it is (no duplicate-key error).
-- =====================================================================================

INSERT INTO reason_code (code, rule_level, field_name, description, partner_action, run_outcome) VALUES
-- File-level rules
('F-EMPTY',              'FILE', NULL, 'File has no data rows', 'Send a file with at least one product row', 'REJECTED_FILE'),
('F-TYPE',               'FILE', NULL, 'Extension is not .csv, or content is not text (zip, Excel, binary)', 'Export as UTF-8 CSV', 'REJECTED_FILE'),
('F-SIZE',               'FILE', NULL, 'File larger than the channel limit (5 MB upload, 10 MB S3/folder)', 'Split the file', 'REJECTED_FILE'),
('F-ROWS',               'FILE', NULL, 'More than the maximum number of data rows (10,000)', 'Split the file, or use the partner API for large full snapshots', 'REJECTED_FILE'),
('F-ENCODING',           'FILE', NULL, 'Not valid UTF-8 (a UTF-8 BOM is accepted)', 'Save the file as UTF-8', 'REJECTED_FILE'),
('F-HEADER',             'FILE', NULL, 'Header is not the catalog template: a template column is missing, a column is not in the template (names must match exactly), or a column appears twice', 'Download the template (GET /api/v1/templates/catalog.csv) and use its header row exactly', 'REJECTED_FILE'),
('F-DUPLICATE',          'FILE', NULL, 'Same file content already processed for this partner', 'None, or send the corrected file', 'SKIPPED_DUPLICATE'),
('F-PARTNER',            'FILE', NULL, 'Unknown or disabled partner, or folder/prefix not mapped to a partner', 'Contact operations', 'REJECTED_FILE'),
('F-THRESHOLD',          'FILE', NULL, 'Rejected rows exceed the partner threshold', 'Review the rejects; an admin approves or discards the run', 'QUARANTINED'),
('F-DEACT-GUARD',        'FILE', NULL, 'A FULL feed would deactivate more than the guard share of active products', 'Confirm whether the file is complete', 'QUARANTINED'),
('F-SOURCE-UNAVAILABLE', 'FILE', NULL, 'Source (partner API, S3) still failing after retries', 'None; operations is alerted and the run is retried', 'FAILED'),
('F-RESUBMIT-PARENT',    'FILE', NULL, 'resubmitOf names a run that does not exist, belongs to another partner, or is not a loaded run', 'Use the run id from the rejects export', 'REJECTED_FILE'),
-- Record-level rules
('R-MALFORMED',          'RECORD', 'row',          'Row cannot be parsed (wrong column count, broken quoting, longer than 64 KB)', 'Fix the row so it has the same columns as the header', NULL),
('R-REQUIRED',           'RECORD', NULL,           'Required value missing or blank', 'Fill in every required column', NULL),
('R-GTIN-FORMAT',        'RECORD', 'gtin',         'GTIN is not exactly 12 digits, or contains characters other than 0-9', 'Send the GTIN as exactly 12 digits, without spaces, letters or signs', NULL),
('R-GTIN-CHECKDIGIT',    'RECORD', 'gtin',         'GTIN check digit does not match (GS1 mod-10)', 'Correct the GTIN; the last digit is wrong', NULL),
('R-GTIN-RESTRICTED',    'RECORD', 'gtin',         'GTIN is all zeros or a restricted-circulation number that is not globally unique', 'Use the globally unique GTIN registered with GS1', NULL),
('R-SKU-FORMAT',         'RECORD', 'partner_sku',  'SKU longer than 64 characters or contains characters other than letters, digits and - _ .', 'Shorten the SKU or remove other characters', NULL),
('R-FIELD-LENGTH',       'RECORD', NULL,           'Value longer than the column allows (brand 100, description 4,000 characters)', 'Shorten the value', NULL),
('R-NAME-LENGTH',        'RECORD', 'product_name', 'Product name shorter than 3 or longer than 255 characters', 'Give a product name of 3 to 255 characters', NULL),
('R-PRICE-FORMAT',       'RECORD', NULL,           'Price is not a plain decimal with at most 2 decimal places', 'Send prices like 48999.00, without separators or currency symbols', NULL),
('R-PRICE-NONPOSITIVE',  'RECORD', NULL,           'Price is zero or negative', 'Send a price greater than 0', NULL),
('R-PRICE-RANGE',        'RECORD', NULL,           'Price is above the configured ceiling', 'Check the price; it is above the allowed maximum', NULL),
('R-PRICE-ABOVE-MRP',    'RECORD', 'price',        'Selling price is greater than MRP', 'Selling price may not exceed MRP', NULL),
('R-CURRENCY',           'RECORD', 'currency',     'Currency is not a valid ISO 4217 code, or is not INR', 'Send prices in INR or leave currency empty', NULL),
('R-CATEGORY',           'RECORD', 'category',     'Category is not in the configured category list', 'Use a category code from the template rules', NULL),
('R-GST-RATE',           'RECORD', 'gst_rate',     'GST rate is present and not in the configured list', 'Use a GST rate from the template rules', NULL),
('R-HSN-FORMAT',         'RECORD', 'hsn_code',     'HSN code is present and not 4, 6 or 8 digits', 'Send a 4, 6 or 8 digit HSN code', NULL),
('R-URL',                'RECORD', 'image_url',    'Image URL is present and not an absolute https URL', 'Send an absolute https:// URL', NULL),
('R-STATUS',             'RECORD', 'status',       'Status is present and not ACTIVE or DISCONTINUED', 'Use ACTIVE or DISCONTINUED', NULL),
('R-UNIT-OF-MEASURE',    'RECORD', 'unit_of_measure', 'Unknown unit of measure, or quantity not a positive number', 'Use EA, KG, G, L, ML or PACK and a positive quantity', NULL),
('R-DATE-FORMAT',        'RECORD', 'launch_date, discontinue_date', 'Date is not a real calendar date in yyyy-MM-dd format', 'Send dates as yyyy-MM-dd, for example 2026-04-01', NULL),
('R-DATE-RANGE',         'RECORD', 'launch_date, discontinue_date', 'Date is before 2000-01-01 or more than one year in the future', 'Check the year; send a date between 2000-01-01 and one year from today', NULL),
('R-DATE-ORDER',         'RECORD', 'discontinue_date', 'discontinue_date is before launch_date', 'Send a discontinue_date on or after the launch_date', NULL),
('R-DUP-IN-FILE',        'RECORD', 'gtin',         'Same GTIN appears again in the file with identical content', 'Remove the repeated row', NULL),
('R-DUP-CONFLICT',       'RECORD', 'gtin',         'Same GTIN or SKU appears again with different content', 'Keep only the correct row for this GTIN / SKU', NULL),
('R-SKU-GTIN-CONFLICT',  'RECORD', 'partner_sku',  'SKU already belongs to a different GTIN for this partner', 'Use a new SKU or correct the GTIN', NULL),
('R-REJECT-REF',         'RECORD', 'reject_ref',   'reject_ref is unknown, from another run, or already resolved', 'Resubmit rows from the latest rejects export of that run', NULL)
ON DUPLICATE KEY UPDATE code = code;   -- already there: keep the existing row
