#!/usr/bin/env bash
# Deletes everything create-resources.sh made: buckets (with every object version), queues, topic,
# secret (immediately, no recovery window), the catalog-sync-app user and its keys, and the budget.
# Run in AWS CloudShell as your admin IAM user:   bash teardown.sh
set -euo pipefail
export AWS_REGION="${AWS_REGION:-ap-south-1}"
export AWS_DEFAULT_REGION="$AWS_REGION"
ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
RAW_BUCKET="catalog-sync-raw-${ACCOUNT_ID}"
INBOUND_BUCKET="catalog-sync-inbound-${ACCOUNT_ID}"
APP_USER="catalog-sync-app"

read -r -p "Delete all catalog-sync resources in account $ACCOUNT_ID ($AWS_REGION)? Type yes: " ok
[[ "$ok" == "yes" ]] || { echo "Cancelled."; exit 1; }

empty_bucket() {   # deletes every object version and delete marker, 1000 at a time
  local b=$1
  aws s3api head-bucket --bucket "$b" >/dev/null 2>&1 || { echo "  bucket $b not found"; return; }
  while true; do
    local batch
    batch=$(aws s3api list-object-versions --bucket "$b" --max-items 1000 --output json \
      --query '{Objects: [Versions[].{Key:Key,VersionId:VersionId}, DeleteMarkers[].{Key:Key,VersionId:VersionId}][] }')
    if [[ "$batch" == *'"Objects": []'* || "$batch" == *'"Objects": null'* ]]; then break; fi
    aws s3api delete-objects --bucket "$b" --delete "$batch" >/dev/null
  done
  aws s3api delete-bucket --bucket "$b"
  echo "  bucket $b deleted"
}

echo "S3"
empty_bucket "$RAW_BUCKET"
empty_bucket "$INBOUND_BUCKET"

echo "SNS / SQS"
TOPIC_ARN="arn:aws:sns:$AWS_REGION:$ACCOUNT_ID:catalog-sync-events"
aws sns delete-topic --topic-arn "$TOPIC_ARN" 2>/dev/null && echo "  topic deleted" || true
for q in catalog-sync-alerts catalog-sync-alerts-dlq; do
  url=$(aws sqs get-queue-url --queue-name "$q" --query QueueUrl --output text 2>/dev/null) || continue
  aws sqs delete-queue --queue-url "$url" && echo "  queue $q deleted"
done

echo "Secrets Manager"
aws secretsmanager delete-secret --secret-id catalog-sync/partners/FRESHMART --force-delete-without-recovery \
  >/dev/null 2>&1 && echo "  secret deleted" || echo "  secret not found"

echo "IAM"
if aws iam get-user --user-name "$APP_USER" >/dev/null 2>&1; then
  for k in $(aws iam list-access-keys --user-name "$APP_USER" --query 'AccessKeyMetadata[].AccessKeyId' --output text); do
    aws iam delete-access-key --user-name "$APP_USER" --access-key-id "$k"
  done
  aws iam delete-user-policy --user-name "$APP_USER" --policy-name catalog-sync-app 2>/dev/null || true
  aws iam delete-user --user-name "$APP_USER" && echo "  user $APP_USER deleted"
fi

echo "Budget"
aws budgets delete-budget --account-id "$ACCOUNT_ID" --budget-name catalog-sync-monthly 2>/dev/null \
  && echo "  budget deleted" || echo "  budget not found"
echo "Teardown finished."
