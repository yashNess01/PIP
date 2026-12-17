# AWS setup for Catalog Sync Service (free account)

This guide sets up a new AWS account so the service can use real AWS for **S3, SNS → SQS and Secrets Manager**, while **MySQL stays on your laptop**. The profile for this is `aws-dev`. Nothing here needs Docker, and nothing needs the AWS CLI on your laptop: the scripts run in **AWS CloudShell**, a browser terminal inside the AWS console.

Time: about 30 minutes. Region: **Asia Pacific (Mumbai) `ap-south-1`** everywhere.

| What | Where it runs in `aws-dev` | Why |
|---|---|---|
| MySQL | Your laptop (as today) | RDS costs money after the trial and adds nothing to the review |
| Files: inbound feeds, raw archive | **Amazon S3** | Shows the S3 channel and the raw archive for real |
| Alerts | **SNS topic → SQS queue (+ dead-letter queue)** | Shows the outbox → SNS → SQS → email path for real |
| Partner API key | **AWS Secrets Manager** | Shows the `AWS` secrets provider for real |
| Email | Log files in `data/mail` (default), or Amazon SES (optional, step 9) | SES starts in a sandbox that only delivers to verified addresses |
| API login | API keys from the seed data | Cognito is not needed for the demo |
| App | Your laptop, `java -jar` | ECS Fargate is the production target in the design, not needed now |

---

## What it costs

New accounts (since July 2025) choose a **Free plan** (6 months or until the $100–$200 credits run out, no charges, but the account closes at the end unless you upgrade) or a **Paid plan** (same credits, then pay as you go). Either works for this guide. With the resources below, the bill is a few cents a month, covered by the credits.

| Service | Price | Our use |
|---|---|---|
| S3 | Free tier 5 GB | A few KB of CSV files. $0 |
| SQS | 1 million requests a month always free | The app long-polls every 10 s: about 260,000 requests a month if it runs 24×7. $0 |
| SNS | 1 million publishes a month free | One message per run. $0 |
| **Secrets Manager** | **$0.40 per secret per month** + $0.05 per 10,000 calls; 30-day free trial for new secrets | 1 secret, read at most every 5 minutes (cached). About **$0.40 a month after the trial** |
| KMS (S3 encryption) | The app asks S3 for SSE-KMS with the AWS-managed `aws/s3` key: no key fee, 20,000 requests a month free | A few requests. $0 |
| AWS Budgets, CloudShell, IAM | Free | |
| SES (optional) | Small per-message price, covered by credits | Only if you do step 9 |

The script creates a **$5 monthly budget** with email alerts at 50% and 100% of actual spend and at 100% of forecast spend. When you are done with the review, run `teardown.sh` (step 11) and the cost goes to zero.

---

## Step 1. Secure the root user (console, 5 minutes)

The email you signed up with is the **root user**. Use it only for this step and for billing.

1. Sign in at https://console.aws.amazon.com as root.
2. Top right: your account name → **Security credentials**.
3. **Multi-factor authentication (MFA) → Assign MFA device** → *Authenticator app* (Google Authenticator, Microsoft Authenticator) or a passkey. Scan, enter two codes, save.
4. On the same page, make sure there are **no access keys** for root. Never create any.

## Step 2. Billing settings (console, 2 minutes)

1. Search bar → **Billing and Cost Management** → **Billing preferences**.
2. Turn on **Receive AWS Free Tier alerts** (and PDF invoices by email if you like).
3. Check which plan you are on: **Free tier** page in the same console. If you are on the Free plan, note the end date.

The cost budget itself is created by the script in step 5.

## Step 3. Create your own admin user (console, 5 minutes)

So you stop using root.

1. Search bar → **IAM** → **Users** → **Create user**.
2. User name: `yash-admin`. Tick **Provide user access to the AWS Management Console**, choose *I want to create an IAM user*, set a password.
3. **Attach policies directly** → tick **AdministratorAccess** → Create user.
4. Copy the **console sign-in URL** shown (`https://<account-id>.signin.aws.amazon.com/console`).
5. Sign out, sign in with that URL as `yash-admin`, then **Security credentials → Assign MFA device** for this user too.

(The AWS-recommended long-term option is IAM Identity Center; an IAM admin user with MFA is fine for a personal learning account.)

## Step 4. Pick the region and open CloudShell

1. Top right region selector → **Asia Pacific (Mumbai) ap-south-1**.
2. Click the **CloudShell** icon (a `>_` in the top bar). A terminal opens with the AWS CLI already signed in as `yash-admin`.

## Step 5. Create the resources with the script (CloudShell, 2 minutes)

1. In CloudShell: **Actions → Upload file**, and upload `scripts/aws/create-resources.sh` from the project (and `scripts/aws/teardown.sh`, `scripts/aws/upload-sample.sh`, `sample-files/stabilo_s3_delta.csv` for later).
2. Run it with the email that should get budget alerts:

   ```bash
   bash create-resources.sh you@example.com
   ```

What it creates (the names are what the code expects):

| Resource | Name | Details |
|---|---|---|
| S3 bucket, raw archive | `catalog-sync-raw-<account-id>` | Bucket names are global, so the account id makes them unique. Public access blocked, encrypted, versioning on, lifecycle: delete after 400 days (design retention) |
| S3 bucket, inbound feeds | `catalog-sync-inbound-<account-id>` | Folders `inbound/AMBIENT/`, `inbound/STABILO/`, `inbound/FRESHMART/`, `inbound/PAPERCO/`. The app moves files to `processed/<PARTNER>/` or `error/<PARTNER>/`, which expire after 90 days |
| SQS dead-letter queue | `catalog-sync-alerts-dlq` | Keeps failed messages 14 days |
| SQS queue | `catalog-sync-alerts` | Visibility 60 s, long polling 10 s, to the DLQ after 5 failed receives, queue policy that lets only our SNS topic send |
| SNS topic | `catalog-sync-events` | Subscribed to the queue with **raw message delivery** (the app reads the event JSON directly) |
| Secret | `catalog-sync/partners/FRESHMART` | The FreshMart partner API key; same name as in the local configuration and in the `partner.api_secret_ref` column |
| IAM user | `catalog-sync-app` | For the app on your laptop. Inline policy below; one access key |
| Budget | `catalog-sync-monthly` | $5 a month, email alerts |

The app user's policy is least privilege: only these buckets, this topic, this queue and secrets under `catalog-sync/*`.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {"Sid": "ListBuckets", "Effect": "Allow", "Action": ["s3:ListBucket"],
     "Resource": ["arn:aws:s3:::catalog-sync-raw-<account-id>", "arn:aws:s3:::catalog-sync-inbound-<account-id>"]},
    {"Sid": "ReadWriteObjects", "Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
     "Resource": ["arn:aws:s3:::catalog-sync-raw-<account-id>/*", "arn:aws:s3:::catalog-sync-inbound-<account-id>/*"]},
    {"Sid": "PublishAlerts", "Effect": "Allow", "Action": ["sns:Publish"],
     "Resource": "arn:aws:sns:ap-south-1:<account-id>:catalog-sync-events"},
    {"Sid": "ConsumeAlerts", "Effect": "Allow",
     "Action": ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility", "sqs:GetQueueAttributes"],
     "Resource": "arn:aws:sqs:ap-south-1:<account-id>:catalog-sync-alerts"},
    {"Sid": "ReadPartnerSecrets", "Effect": "Allow", "Action": ["secretsmanager:GetSecretValue"],
     "Resource": "arn:aws:secretsmanager:ap-south-1:<account-id>:secret:catalog-sync/*"}
  ]
}
```

The script is safe to run again: it reuses what exists and never creates a second access key.

3. At the end it writes **`catalog-sync-aws.env`**:

   ```
   SPRING_PROFILES_ACTIVE=aws-dev
   AWS_REGION=ap-south-1
   RAW_BUCKET=catalog-sync-raw-<account-id>
   INBOUND_BUCKET=catalog-sync-inbound-<account-id>
   SNS_TOPIC_ARN=arn:aws:sns:ap-south-1:<account-id>:catalog-sync-events
   SQS_QUEUE_URL=https://sqs.ap-south-1.amazonaws.com/<account-id>/catalog-sync-alerts
   AWS_ACCESS_KEY_ID=AKIA...
   AWS_SECRET_ACCESS_KEY=...
   ```

4. **Actions → Download file** → `catalog-sync-aws.env`. Save it **outside** the project folder (for example `C:\Users\P7120076\aws\catalog-sync-aws.env`), because it holds an access key. Then delete it from CloudShell: `rm catalog-sync-aws.env`.
5. Open the email from AWS Budgets if one arrives and confirm it.

## Step 6. Check in the console (optional, 2 minutes)

- **S3**: two buckets, the inbound one with four `inbound/<PARTNER>/` folders.
- **SNS → Topics → catalog-sync-events → Subscriptions**: one SQS subscription, status *Confirmed*.
- **Secrets Manager**: `catalog-sync/partners/FRESHMART`.
- **IAM → Users → catalog-sync-app → Permissions**: inline policy `catalog-sync-app`.

## Step 7. Run the app on your laptop against AWS

MySQL must be running as before. In PowerShell, from the project folder:

```powershell
.\scripts\local\run-aws-dev.ps1 -EnvFile C:\Users\P7120076\aws\catalog-sync-aws.env
```

It loads the file into this window only, sets the `aws-dev` profile and starts the jar. Expected in the log:

```
Secrets provider: AWS (AWS Secrets Manager)
Started CatalogSyncApplication in ... seconds
```

and `curl.exe -s http://localhost:8080/actuator/info` shows:

```json
{"catalogSync":{"storage":"S3","secretsProvider":"AWS (AWS Secrets Manager)","notificationPublisher":"SNS","emailDelivery":"LOG", ...}}
```

**Other ways to give credentials** (pick one; the AWS SDK's default chain finds them):

- Environment variables `AWS_ACCESS_KEY_ID` and `AWS_SECRET_ACCESS_KEY` (what the script above does), set in the IDE run configuration if you start from IntelliJ. Also set `SPRING_PROFILES_ACTIVE=aws-dev`, `RAW_BUCKET`, `INBOUND_BUCKET`, `SNS_TOPIC_ARN`, `SQS_QUEUE_URL`.
- If the AWS CLI is allowed on the laptop: `aws configure --profile catalog-sync` (paste the key, region `ap-south-1`), then set `AWS_PROFILE=catalog-sync` instead of the two key variables.

Never put the keys in `application*.yml`, in the README or in Git. `.gitignore` already ignores `catalog-sync-aws.env`.

## Step 8. Try it

**S3 channel (STABILO).** In CloudShell (after uploading `stabilo_s3_delta.csv` in step 5):

```bash
bash upload-sample.sh stabilo_s3_delta.csv
```

Then on the laptop:

```powershell
'{"partnerCode":"STABILO"}' | Set-Content -Encoding ascii trigger.json
curl.exe -s -H "X-API-Key: local-operator-key" -H "Content-Type: application/json" --data-binary "@trigger.json" http://localhost:8080/api/v1/runs
curl.exe -s -H "X-API-Key: local-operator-key" "http://localhost:8080/api/v1/runs?partnerCode=STABILO"
```

Expected: run `COMPLETED_WITH_REJECTS`, 5 rows, 4 inserted, 1 rejected (price above MRP). In S3: the file moved from `inbound/STABILO/` to `processed/STABILO/`, and a copy under `raw/STABILO/<yyyy>/<mm>/<dd>/<runId>_stabilo_s3_delta.csv` in the raw bucket.

**SNS → SQS alerts.** Any upload (for example step 4 of `demo-review1.ps1`) publishes a RUN_SUMMARY event to SNS; the app reads it back from SQS and writes the email to `data\mail`. Log lines to show: `Sent RUN_SUMMARY email for run ...`. In the console, **SQS → catalog-sync-alerts → Monitoring** shows messages received and deleted.

**Secrets Manager.** The startup log and `/actuator/info` show the AWS provider. To show the secret being read, trigger a FRESHMART run: `aws-dev` also enables the built-in FreshMart API stub, which checks the key read from Secrets Manager.

## Step 9 (optional). Real email with Amazon SES

SES starts in the **sandbox**: you can send only to and from **verified** addresses, up to 200 a day. That is enough for a demo.

1. Console → **Amazon SES** (region Mumbai) → **Identities → Create identity → Email address** → your email → open the verification link.
2. **SMTP settings → Create SMTP credentials** → it creates an IAM user and shows an SMTP user name and password once. Save them with the env file.
3. Add to `catalog-sync-aws.env`:

   ```
   EMAIL_DELIVERY=SMTP
   SMTP_HOST=email-smtp.ap-south-1.amazonaws.com
   SMTP_PORT=587
   SMTP_USER=<smtp user name>
   SMTP_PASSWORD=<smtp password>
   FROM_EMAIL=<your verified email>
   OPS_EMAIL=<your verified email>
   ```

4. The seed partner contacts use `@*.example` addresses, which SES will refuse in the sandbox (the outbox keeps retrying, nothing breaks). To receive the partner summaries too, change a contact's email to your verified address (`PUT /api/v1/partners/AMBIENT` with an admin key, or directly in `partner_contact`).

Leaving `EMAIL_DELIVERY=LOG` is fine for the review.

## Step 10. What still stays local, and why

- **MySQL**: RDS would be the production database (design section 20.2). For the review, local MySQL keeps it free and simple; the schema is identical.
- **Cognito**: the `aws` production profile expects `JWT_ISSUER_URI`; `aws-dev` uses the API keys instead.
- **ECS, ALB, WAF**: the production deployment in the design. Not needed to show the integrations.

## Step 11. Tear down (CloudShell, 1 minute)

```bash
bash teardown.sh
```

Type `yes`. It deletes both buckets (every object version), the topic, both queues, the secret (immediately, no 7-day recovery window), the `catalog-sync-app` user and its keys, and the budget. Your admin user and root MFA stay.

If an access key ever leaks: IAM → Users → `catalog-sync-app` → Security credentials → **Deactivate** and delete the key, then run `create-resources.sh` again for a new one.

---

## Files

| File | What it is |
|---|---|
| `scripts/aws/create-resources.sh` | Creates everything above (CloudShell) |
| `scripts/aws/teardown.sh` | Deletes everything above |
| `scripts/aws/upload-sample.sh` | Puts a feed in `inbound/STABILO/` |
| `scripts/local/run-aws-dev.ps1` | Runs the app on the laptop with the env file |
| `src/main/resources/application-aws-dev.yml` | The `aws-dev` profile: S3, SNS/SQS, Secrets Manager, local MySQL, API keys |

The scripts were tested against an AWS API emulator (moto): create, rerun, the app's S3 channel, raw archive, SNS → SQS → email, and teardown. The first run in a real account is the final check; if a step fails, the error names the call, and the script can be run again.
