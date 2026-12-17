<#
.SYNOPSIS
  Runs Catalog Sync Service without Docker: a locally installed MySQL, profile local-fs,
  files on disk, secrets from environment variables, emails written to data\mail.

.EXAMPLE
  # from the project root, in PowerShell
  .\scripts\local\run-local.ps1              # nightly folder mode (trigger the folder with POST /runs)
  .\scripts\local\run-local.ps1 -Polling     # also watch data\inbound\<PARTNER> every 15 s
  .\scripts\local\run-local.ps1 -Build       # mvnw package -Pfast first, then run the jar
#>
param(
    [switch]$Polling,
    [switch]$Build,
    [int]$Port = 8080,
    [string]$DbHost = "localhost",
    [int]$DbPort = 3306,
    [string]$DbName = "catalog_sync",
    [string]$DbUser = "catalog",
    [string]$DbPassword = "catalog"
)
$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..\..")
Set-Location $root

$env:SPRING_PROFILES_ACTIVE = "local-fs"
$env:SERVER_PORT = "$Port"
$env:DB_HOST = $DbHost; $env:DB_PORT = "$DbPort"; $env:DB_NAME = $DbName
$env:DB_USER = $DbUser; $env:DB_PASSWORD = $DbPassword
$env:EMAIL_DELIVERY = "LOG"                       # no SMTP server: emails go to data\mail\*.txt
$env:FOLDER_ROOT = "data/inbound"; $env:STORAGE_ROOT = "data/storage"; $env:MAIL_DIR = "data/mail"
$env:LOG_FORMAT = ""                              # readable console logs
# Partner secret read by the LOCAL secrets provider (same name as in AWS Secrets Manager)
if (-not $env:CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART) {
    $env:CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART = "local-freshmart-key"
}
if ($Polling) {
    $env:FOLDER_MODE = "POLLING"; $env:FOLDER_POLL_INTERVAL = "15s"; $env:FOLDER_STABLE_FOR = "5s"
} else {
    $env:FOLDER_MODE = "SCHEDULED"
}
foreach ($p in "AMBIENT", "STABILO", "FRESHMART", "PAPERCO") {
    New-Item -ItemType Directory -Force -Path (Join-Path "data/inbound" $p) | Out-Null
}

$jar = "target/catalog-sync-service-0.1.0-SNAPSHOT.jar"
$mvnw = Join-Path $root "mvnw.cmd"
if (-not (Test-Path $mvnw)) { $mvnw = Join-Path $root "mvnw" }
if ($Build -or -not (Test-Path $jar)) {
    Write-Host "Building (unit tests only)..." -ForegroundColor Cyan
    & $mvnw -q -Pfast -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Build failed" }
}
Write-Host "Starting on http://localhost:$Port (profile local-fs, MySQL $DbHost`:$DbPort/$DbName, folder mode $env:FOLDER_MODE)" -ForegroundColor Green
Write-Host "Swagger UI: http://localhost:$Port/swagger-ui.html   Emails: data\mail   Shared folder: data\inbound\<PARTNER>"
java -jar $jar
