#!/usr/bin/env bash
# Puts the STABILO sample feed into the inbound bucket, where the S3 channel picks it up
# (nightly job, or POST /api/v1/runs {"partnerCode":"STABILO"}). Run in CloudShell after
# uploading sample-files/stabilo_s3_delta.csv there (Actions > Upload file).
set -euo pipefail
export AWS_DEFAULT_REGION="${AWS_REGION:-ap-south-1}"
ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
FILE="${1:-stabilo_s3_delta.csv}"
aws s3 cp "$FILE" "s3://catalog-sync-inbound-${ACCOUNT_ID}/inbound/STABILO/$(basename "$FILE")"
