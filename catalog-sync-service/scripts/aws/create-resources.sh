#!/usr/bin/env bash
# =====================================================================================
# Creates every AWS resource Catalog Sync Service needs for the aws-dev profile
# (laptop + real AWS, MySQL stays local). Run it in AWS CloudShell (region ap-south-1),
# signed in as your admin IAM user, NOT as root:
#
#   bash create-resources.sh you@example.com
#
# The e-mail receives the budget alerts. Safe to run twice: existing resources are reused.
# At the end it writes catalog-sync-aws.env (bucket names, ARNs, URLs and the app user's
# access key). Download it (CloudShell: Actions > Download file), keep it private, and
# delete it from CloudShell. Undo everything with teardown.sh.
# =====================================================================================
set -euo pipefail

ALERT_EMAIL="${1:?usage: bash create-resources.sh you@example.com}"
export AWS_REGION="${AWS_REGION:-ap-south-1}"
export AWS_DEFAULT_REGION="$AWS_REGION"
BUDGET_USD="${BUDGET_USD:-5}"
APP_USER="catalog-sync-app"
PARTNER_SECRET_NAME="catalog-sync/partners/FRESHMART"
PARTNER_SECRET_VALUE="${PARTNER_SECRET_VALUE:-local-freshmart-key}"   # matches the local partner API stub

ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
CALLER=$(aws sts get-caller-identity --query Arn --output text)
if [[ "$CALLER" == *":root" ]]; then
  echo "You are signed in as root. Sign in as your admin IAM user and run this again." >&2
  exit 1
fi
RAW_BUCKET="catalog-sync-raw-${ACCOUNT_ID}"          # bucket names are global, so the account id makes them unique
INBOUND_BUCKET="catalog-sync-inbound-${ACCOUNT_ID}"
echo "Account $ACCOUNT_ID, region $AWS_REGION, caller $CALLER"

bucket() {   # bucket <name>
  if aws s3api head-bucket --bucket "$1" >/dev/null 2>&1; then
    echo "  bucket $1 exists"
  else
    aws s3api create-bucket --bucket "$1" --create-bucket-configuration LocationConstraint="$AWS_REGION" >/dev/null
    echo "  bucket $1 created"
  fi
  aws s3api put-public-access-block --bucket "$1" --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
  aws s3api put-bucket-encryption --bucket "$1" --server-side-encryption-configuration \
    '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"},"BucketKeyEnabled":true}]}'
}

echo "1/6 S3 buckets"
bucket "$RAW_BUCKET"
bucket "$INBOUND_BUCKET"
aws s3api put-bucket-versioning --bucket "$RAW_BUCKET" --versioning-configuration Status=Enabled
# Retention from the design: raw files 400 days; processed/ and error/ copies 90 days
aws s3api put-bucket-lifecycle-configuration --bucket "$RAW_BUCKET" --lifecycle-configuration \
  '{"Rules":[{"ID":"raw-400d","Status":"Enabled","Filter":{"Prefix":""},"Expiration":{"Days":400},"NoncurrentVersionExpiration":{"NoncurrentDays":30},"AbortIncompleteMultipartUpload":{"DaysAfterInitiation":7}}]}'
aws s3api put-bucket-lifecycle-configuration --bucket "$INBOUND_BUCKET" --lifecycle-configuration \
  '{"Rules":[{"ID":"processed-90d","Status":"Enabled","Filter":{"Prefix":"processed/"},"Expiration":{"Days":90}},{"ID":"error-90d","Status":"Enabled","Filter":{"Prefix":"error/"},"Expiration":{"Days":90}}]}'
for p in AMBIENT STABILO FRESHMART PAPERCO; do
  aws s3api put-object --bucket "$INBOUND_BUCKET" --key "inbound/$p/" >/dev/null   # empty "folder" markers for the console
done

echo "2/6 SQS queue + dead-letter queue"
DLQ_URL=$(aws sqs create-queue --queue-name catalog-sync-alerts-dlq \
  --attributes MessageRetentionPeriod=1209600 --query QueueUrl --output text)
DLQ_ARN=$(aws sqs get-queue-attributes --queue-url "$DLQ_URL" --attribute-names QueueArn --query Attributes.QueueArn --output text)
Q_URL=$(aws sqs create-queue --queue-name catalog-sync-alerts --query QueueUrl --output text)
Q_ARN=$(aws sqs get-queue-attributes --queue-url "$Q_URL" --attribute-names QueueArn --query Attributes.QueueArn --output text)

echo "3/6 SNS topic, subscribed to the queue (raw delivery)"
TOPIC_ARN=$(aws sns create-topic --name catalog-sync-events --query TopicArn --output text)
cat > /tmp/cs-queue-attrs.json <<JSON
{
  "VisibilityTimeout": "60",
  "ReceiveMessageWaitTimeSeconds": "10",
  "RedrivePolicy": "{\"deadLetterTargetArn\":\"$DLQ_ARN\",\"maxReceiveCount\":\"5\"}",
  "Policy": "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"AllowCatalogSyncTopic\",\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"sns.amazonaws.com\"},\"Action\":\"sqs:SendMessage\",\"Resource\":\"$Q_ARN\",\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"$TOPIC_ARN\"}}}]}"
}
JSON
aws sqs set-queue-attributes --queue-url "$Q_URL" --attributes file:///tmp/cs-queue-attrs.json
if ! aws sns list-subscriptions-by-topic --topic-arn "$TOPIC_ARN" --query 'Subscriptions[].Endpoint' --output text | grep -q "$Q_ARN"; then
  aws sns subscribe --topic-arn "$TOPIC_ARN" --protocol sqs --notification-endpoint "$Q_ARN" \
    --attributes RawMessageDelivery=true >/dev/null
fi

echo "4/6 Secrets Manager secret $PARTNER_SECRET_NAME (about USD 0.40 a month after the 30-day trial)"
if aws secretsmanager describe-secret --secret-id "$PARTNER_SECRET_NAME" >/dev/null 2>&1; then
  echo "  secret exists (value unchanged)"
else
  aws secretsmanager create-secret --name "$PARTNER_SECRET_NAME" \
    --description "FreshMart partner API key used by catalog-sync" \
    --secret-string "$PARTNER_SECRET_VALUE" >/dev/null
  echo "  secret created"
fi

echo "5/6 IAM user $APP_USER with a least-privilege policy"
cat > /tmp/cs-app-policy.json <<JSON
{
  "Version": "2012-10-17",
  "Statement": [
    {"Sid": "ListBuckets", "Effect": "Allow", "Action": ["s3:ListBucket"],
     "Resource": ["arn:aws:s3:::$RAW_BUCKET", "arn:aws:s3:::$INBOUND_BUCKET"]},
    {"Sid": "ReadWriteObjects", "Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
     "Resource": ["arn:aws:s3:::$RAW_BUCKET/*", "arn:aws:s3:::$INBOUND_BUCKET/*"]},
    {"Sid": "PublishAlerts", "Effect": "Allow", "Action": ["sns:Publish"], "Resource": "$TOPIC_ARN"},
    {"Sid": "ConsumeAlerts", "Effect": "Allow",
     "Action": ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility", "sqs:GetQueueAttributes"],
     "Resource": "$Q_ARN"},
    {"Sid": "ReadPartnerSecrets", "Effect": "Allow", "Action": ["secretsmanager:GetSecretValue"],
     "Resource": "arn:aws:secretsmanager:$AWS_REGION:$ACCOUNT_ID:secret:catalog-sync/*"}
  ]
}
JSON
aws iam get-user --user-name "$APP_USER" >/dev/null 2>&1 || aws iam create-user --user-name "$APP_USER" \
  --tags Key=project,Value=catalog-sync >/dev/null
aws iam put-user-policy --user-name "$APP_USER" --policy-name catalog-sync-app \
  --policy-document file:///tmp/cs-app-policy.json
KEYS=$(aws iam list-access-keys --user-name "$APP_USER" --query 'length(AccessKeyMetadata)' --output text)
ACCESS_KEY_ID=""; SECRET_ACCESS_KEY=""
if [[ "$KEYS" == "0" ]]; then
  read -r ACCESS_KEY_ID SECRET_ACCESS_KEY < <(aws iam create-access-key --user-name "$APP_USER" \
    --query 'AccessKey.[AccessKeyId,SecretAccessKey]' --output text)
  echo "  access key created"
else
  echo "  user already has an access key; not creating another (rotate it in the console if you lost it)"
fi

echo "6/6 Monthly cost budget of USD $BUDGET_USD with e-mail alerts to $ALERT_EMAIL"
if aws budgets describe-budget --account-id "$ACCOUNT_ID" --budget-name catalog-sync-monthly >/dev/null 2>&1; then
  echo "  budget exists"
else
  cat > /tmp/cs-budget.json <<JSON
{"BudgetName": "catalog-sync-monthly", "BudgetType": "COST", "TimeUnit": "MONTHLY",
 "BudgetLimit": {"Amount": "$BUDGET_USD", "Unit": "USD"}}
JSON
  cat > /tmp/cs-budget-notes.json <<JSON
[
 {"Notification": {"NotificationType": "ACTUAL", "ComparisonOperator": "GREATER_THAN", "Threshold": 50, "ThresholdType": "PERCENTAGE"},
  "Subscribers": [{"SubscriptionType": "EMAIL", "Address": "$ALERT_EMAIL"}]},
 {"Notification": {"NotificationType": "ACTUAL", "ComparisonOperator": "GREATER_THAN", "Threshold": 100, "ThresholdType": "PERCENTAGE"},
  "Subscribers": [{"SubscriptionType": "EMAIL", "Address": "$ALERT_EMAIL"}]},
 {"Notification": {"NotificationType": "FORECASTED", "ComparisonOperator": "GREATER_THAN", "Threshold": 100, "ThresholdType": "PERCENTAGE"},
  "Subscribers": [{"SubscriptionType": "EMAIL", "Address": "$ALERT_EMAIL"}]}
]
JSON
  aws budgets create-budget --account-id "$ACCOUNT_ID" --budget file:///tmp/cs-budget.json \
    --notifications-with-subscribers file:///tmp/cs-budget-notes.json
  echo "  budget created"
fi

ENV_FILE="catalog-sync-aws.env"
OLD_KEYS=""
if [[ -z "$ACCESS_KEY_ID" && -f "$ENV_FILE" ]]; then
  OLD_KEYS=$(grep -E '^AWS_(ACCESS_KEY_ID|SECRET_ACCESS_KEY)=' "$ENV_FILE" || true)   # keep the key from the first run
fi
{
  echo "# Catalog Sync Service, profile aws-dev. Created $(date -u +%Y-%m-%dT%H:%MZ) for account $ACCOUNT_ID."
  echo "# PRIVATE: contains an access key. Never commit or share this file."
  echo "SPRING_PROFILES_ACTIVE=aws-dev"
  echo "AWS_REGION=$AWS_REGION"
  echo "RAW_BUCKET=$RAW_BUCKET"
  echo "INBOUND_BUCKET=$INBOUND_BUCKET"
  echo "SNS_TOPIC_ARN=$TOPIC_ARN"
  echo "SQS_QUEUE_URL=$Q_URL"
  if [[ -n "$ACCESS_KEY_ID" ]]; then
    echo "AWS_ACCESS_KEY_ID=$ACCESS_KEY_ID"
    echo "AWS_SECRET_ACCESS_KEY=$SECRET_ACCESS_KEY"
  elif [[ -n "$OLD_KEYS" ]]; then
    echo "$OLD_KEYS"
  else
    echo "# AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY: use the key you saved the first time"
  fi
} > "$ENV_FILE.tmp" && mv "$ENV_FILE.tmp" "$ENV_FILE"
chmod 600 "$ENV_FILE"
rm -f /tmp/cs-*.json

echo
echo "Done. Wrote $(pwd)/$ENV_FILE"
echo "Next: download it (Actions > Download file), then delete it here:  rm $ENV_FILE"
echo "Confirm the budget e-mail subscription if AWS sends one."
