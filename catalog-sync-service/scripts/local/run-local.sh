#!/usr/bin/env bash
# Runs the service locally: MySQL installed on the laptop, profile local-fs, emails written to data/mail.
# Usage: scripts/local/run-local.sh [--polling]      (run from the project root)
set -euo pipefail
cd "$(dirname "$0")/../.."

export SPRING_PROFILES_ACTIVE=local-fs
export DB_HOST="${DB_HOST:-localhost}" DB_PORT="${DB_PORT:-3306}" DB_NAME="${DB_NAME:-catalog_sync}"
export DB_USER="${DB_USER:-catalog}" DB_PASSWORD="${DB_PASSWORD:-catalog}"
export EMAIL_DELIVERY="${EMAIL_DELIVERY:-LOG}"          # no SMTP server: emails go to data/mail/*.txt
export FOLDER_ROOT="${FOLDER_ROOT:-data/inbound}" STORAGE_ROOT="${STORAGE_ROOT:-data/storage}" MAIL_DIR="${MAIL_DIR:-data/mail}"
# Partner secret for FRESHMART, read by the LOCAL secrets provider (never committed)
export CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART="${CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART:-local-freshmart-key}"
if [[ "${1:-}" == "--polling" ]]; then
  export FOLDER_MODE=POLLING FOLDER_POLL_INTERVAL=15s FOLDER_STABLE_FOR=5s
fi
for p in AMBIENT STABILO FRESHMART PAPERCO; do mkdir -p "$FOLDER_ROOT/$p"; done

if [[ -f target/catalog-sync-service-0.1.0-SNAPSHOT.jar ]]; then
  exec java -jar target/catalog-sync-service-0.1.0-SNAPSHOT.jar
else
  exec ./mvnw -q spring-boot:run
fi
