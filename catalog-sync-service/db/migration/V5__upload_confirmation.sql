-- =====================================================================================
-- Uploads are decided by the person who uploaded the file, automatic feeds by an admin:
--   * F-DEACT-CONFIRM (new): an uploaded FULL file would switch off many products; the uploader confirms or cancels.
--   * F-THRESHOLD: an uploaded file with too many rejected rows is now returned for correction.
-- Safe to run again. A partner_action text that was edited by hand is left as it is.
-- =====================================================================================

INSERT INTO reason_code (code, rule_level, field_name, description, partner_action, run_outcome) VALUES
('F-DEACT-CONFIRM',      'FILE', NULL, 'An uploaded FULL file would switch off more than the guard share of active products', 'Check the listed products, then confirm or cancel the upload', 'QUARANTINED')
ON DUPLICATE KEY UPDATE code = code;   -- already there: keep the existing row

UPDATE reason_code
SET partner_action = 'Correct the rejected rows and upload the whole file again; for automatic feeds an admin approves or discards the run'
WHERE code = 'F-THRESHOLD' AND partner_action = 'Review the rejects; an admin approves or discards the run';
