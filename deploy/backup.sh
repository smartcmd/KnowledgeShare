#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
mkdir -p backups
file="backups/hub-$(date -u +%Y%m%dT%H%M%SZ).sql.gz"
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump -uhub --single-transaction --no-tablespaces --set-gtid-purged=OFF --skip-lock-tables --ignore-table=hub.sessions hub' | gzip > "$file.part"
gzip -t "$file.part"
mv "$file.part" "$file"
echo "$file"
