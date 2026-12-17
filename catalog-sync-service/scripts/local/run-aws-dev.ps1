<#
.SYNOPSIS
  Runs Catalog Sync Service on the laptop against a real AWS account (profile aws-dev):
  MySQL stays local; S3, SNS -> SQS and Secrets Manager are AWS (ap-south-1).

.EXAMPLE
  .\scripts\local\run-aws-dev.ps1 -EnvFile C:\Users\me\Downloads\catalog-sync-aws.env
  The env file is the one scripts/aws/create-resources.sh wrote in CloudShell. Keep it outside the project
  folder (it holds an access key). Variables already set in this window win over the file.
#>
param(
    [Parameter(Mandatory = $true)][string]$EnvFile,
    [int]$Port = 8080,
    [string]$DbUser = "catalog",
    [string]$DbPassword = "catalog",
    [switch]$Build
)
$ErrorActionPreference = "Stop"
Set-Location (Resolve-Path (Join-Path $PSScriptRoot "..\.."))
if (-not (Test-Path $EnvFile)) { throw "Env file not found: $EnvFile" }

foreach ($line in Get-Content $EnvFile) {
    if ($line -match '^\s*#' -or $line -notmatch '=') { continue }
    $name, $value = $line.Split('=', 2)
    $name = $name.Trim()
    if (-not [Environment]::GetEnvironmentVariable($name)) { Set-Item -Path "env:$name" -Value $value.Trim() }
}
foreach ($required in "RAW_BUCKET", "INBOUND_BUCKET", "SNS_TOPIC_ARN", "SQS_QUEUE_URL") {
    if (-not [Environment]::GetEnvironmentVariable($required)) { throw "$required is missing from $EnvFile" }
}
if (-not $env:AWS_ACCESS_KEY_ID -and -not $env:AWS_PROFILE) {
    Write-Warning "No AWS_ACCESS_KEY_ID or AWS_PROFILE: the SDK will try ~/.aws/credentials (aws configure)."
}
$env:SPRING_PROFILES_ACTIVE = "aws-dev"
$env:SERVER_PORT = "$Port"
$env:DB_USER = $DbUser; $env:DB_PASSWORD = $DbPassword
if (-not $env:EMAIL_DELIVERY) { $env:EMAIL_DELIVERY = "LOG" }
$env:LOG_FORMAT = ""

$jar = "target/catalog-sync-service-0.1.0-SNAPSHOT.jar"
if ($Build -or -not (Test-Path $jar)) {
    $mvnw = Join-Path (Get-Location) "mvnw.cmd"; if (-not (Test-Path $mvnw)) { $mvnw = Join-Path (Get-Location) "mvnw" }; & $mvnw -q -Pfast -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Build failed" }
}
Write-Host "Starting with profile aws-dev: buckets $env:RAW_BUCKET / $env:INBOUND_BUCKET, region $env:AWS_REGION" -ForegroundColor Green
java -jar $jar
