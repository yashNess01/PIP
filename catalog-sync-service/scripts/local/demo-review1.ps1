<#
.SYNOPSIS
  Review 1 demo, step by step. Start the service first (.\scripts\local\run-local.ps1 -Polling),
  then run this from the project root in a second PowerShell window:  .\scripts\local\demo-review1.ps1
  Each step prints what it does and waits for Enter. Run it on a fresh database (see the demo script, step 0).
#>
param([string]$Base = "http://localhost:8080", [switch]$NoPause)
$ErrorActionPreference = "Stop"
Set-Location (Resolve-Path (Join-Path $PSScriptRoot "..\.."))
$curl = "curl"
if (Get-Command curl.exe -ErrorAction SilentlyContinue) { $curl = "curl.exe" }   # Windows: not the Invoke-WebRequest alias
$api = "$Base/api/v1"
$partner = "X-API-Key: local-ambient-key"
$operator = "X-API-Key: local-operator-key"

function Step([string]$title) {
    Write-Host ""
    Write-Host "=== $title ===" -ForegroundColor Cyan
    if (-not $NoPause) { Read-Host "Press Enter to run" | Out-Null }
}
function Show($json) { $json | ConvertFrom-Json | ConvertTo-Json -Depth 6 | Write-Host }
function WaitRun([string]$runId) {
    for ($i = 0; $i -lt 60; $i++) {
        $run = (& $curl -s -H $partner "$api/runs/$runId") | ConvertFrom-Json
        if ($run.status -ne "IN_PROGRESS") { return $run }
        Start-Sleep -Milliseconds 500
    }
    throw "Run $runId did not finish"
}

Step "1. Health and which implementation sits behind each abstraction (/actuator/info)"
Show (& $curl -s "$Base/actuator/health")
Show (& $curl -s "$Base/actuator/info")

Step "2. Supplier template and the rules download (validators, generated from the rule classes)"
& $curl -s -H $partner "$api/templates/catalog.csv"
Write-Host ""
$rules = (& $curl -s -H $partner "$api/templates/rules") | ConvertFrom-Json
$rules.recordRules | Where-Object { $_.code -match "GTIN|CURRENCY|PRICE|DATE" } | Format-Table code, field, constraint -AutoSize | Out-String -Width 200 | Write-Host

Step "3. Validators: dry run of sample-files\ambient_validator_showcase.csv (13 rows, one broken rule per row, nothing loaded)"
$dry = (& $curl -s -H $partner -F "file=@sample-files/ambient_validator_showcase.csv" "$api/ingestions/uploads?partnerCode=AMBIENT&mode=validate") | ConvertFrom-Json
Write-Host "status=$($dry.status) total=$($dry.counts.total) valid=$($dry.counts.valid) rejected=$($dry.counts.rejected) wouldBeQuarantined=$($dry.wouldBeQuarantined)"
$rej = (& $curl -s -H $partner "$api/runs/$($dry.runId)/rejects?size=50") | ConvertFrom-Json
$rej.content | ForEach-Object { [pscustomobject]@{ row = $_.rowNumber; gtin = $_.gtin; code = $_.reasons[0].code; message = $_.reasons[0].message } } |
    Format-Table -AutoSize | Out-String -Width 220 | Write-Host

Step "4. REST upload: sample-files\ambient_full_valid_and_rejects.csv (expect a direct answer: COMPLETED_WITH_REJECTS 8 inserted / 2 rejected)"
$acc = (& $curl -s -H $partner -F "file=@sample-files/ambient_full_valid_and_rejects.csv" "$api/ingestions/uploads?partnerCode=AMBIENT") | ConvertFrom-Json
Write-Host "result=$($acc.result) runId=$($acc.runId)"
$run1 = WaitRun $acc.runId
Write-Host "status=$($run1.status)  '$($run1.statusText)'"
$run1.counts | Format-List | Out-String | Write-Host

Step "5. Same file again: duplicate detection by SHA-256 (expect 409 DUPLICATE_FILE)"
& $curl -s -w "`nHTTP %{http_code}`n" -H $partner -F "file=@sample-files/ambient_full_valid_and_rejects.csv" "$api/ingestions/uploads?partnerCode=AMBIENT"

Step "6. Rejects export (row_number + reject_ref + columns as sent + error_description + how_to_fix) saved as rejects.csv"
& $curl -s -H $partner "$api/runs/$($run1.runId)/rejects/export" -o rejects.csv
Get-Content rejects.csv | Write-Host

Step "7. Fix the two rows and resubmit only them (expect RESUBMIT run SUCCEEDED, original rejects RESOLVED)"
(Get-Content rejects.csv) -replace ",901234567899,AMB-BAD-1", ",901234567898,AMB-BAD-1" -replace "999.00,1299.00", "999.00,899.00" |
    Set-Content -Encoding UTF8 rejects-fixed.csv
$acc2 = (& $curl -s -H $partner -F "file=@rejects-fixed.csv" "$api/ingestions/uploads?partnerCode=AMBIENT&resubmitOf=$($run1.runId)") | ConvertFrom-Json
$run2 = WaitRun $acc2.runId
Write-Host "resubmit: status=$($run2.status) trigger=$($run2.trigger) inserted=$($run2.counts.inserted)"
$orig = (& $curl -s -H $partner "$api/runs/$($run1.runId)") | ConvertFrom-Json
Write-Host "original run rejects: open=$($orig.rejectResolution.open) resolved=$($orig.rejectResolution.resolved)"

Step "8. Shared folder: copy two PaperCo files into data\inbound\PAPERCO (template header; one file with the partner's own header, refused)"
Copy-Item sample-files/paperco_folder_feed.csv data/inbound/PAPERCO/
Copy-Item sample-files/paperco_bad_header.csv data/inbound/PAPERCO/
Write-Host "Copied. With -Polling the service picks them up within ~20 s. Otherwise trigger now:"
Write-Host "  POST /api/v1/runs {""partnerCode"":""PAPERCO""}"
if ((((& $curl -s "$Base/actuator/info") | ConvertFrom-Json).catalogSync.folderMode) -ne "POLLING") {
    Set-Content -Encoding ascii -Path trigger-paperco.json -Value '{"partnerCode":"PAPERCO"}'
    & $curl -s -H $operator -H "Content-Type: application/json" --data-binary "@trigger-paperco.json" "$api/runs"
    Write-Host ""
}
Write-Host "Waiting 25 s..."
Start-Sleep -Seconds 25
Get-ChildItem -Recurse -File data/inbound/PAPERCO | ForEach-Object { $_.FullName.Substring((Get-Location).Path.Length + 1) } | Write-Host
$runs = (& $curl -s -H $operator "$api/runs?partnerCode=PAPERCO") | ConvertFrom-Json
$runs.content | Format-Table fileName, status, statusText -AutoSize | Out-String -Width 220 | Write-Host

Step "9. Emails (RUN_SUMMARY to the partner, alerts to ops) written to data\mail"
Get-ChildItem data/mail | Sort-Object Name | Select-Object -Last 4 | ForEach-Object { Write-Host "--- $($_.Name)"; Get-Content $_.FullName -TotalCount 4 | Write-Host }

Write-Host ""
Write-Host "Demo finished." -ForegroundColor Green
