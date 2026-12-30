#!/usr/bin/env bash
# Restore into an isolated database. No production services or data volumes are attached.
set -euo pipefail
dump=${1:?Pass the path to a compressed MySQL backup}
gzip -t "$dump"
name="hub-restore-$$"
docker run -d --network none --name "$name" --memory=850m \
  -e MYSQL_ALLOW_EMPTY_PASSWORD=yes -e MYSQL_DATABASE=hub \
  --tmpfs /var/lib/mysql:rw,size=550m mysql:8.4 \
  --skip-log-bin --innodb-buffer-pool-size=96M --performance-schema=OFF >/dev/null
trap 'docker stop -t 15 "$name" >/dev/null && docker container rm -v "$name" >/dev/null' EXIT
for i in $(seq 1 80); do
  if docker exec "$name" mysqladmin -uroot -h127.0.0.1 ping --silent >/dev/null 2>&1; then break; fi
  sleep 1
done
gzip -dc "$dump" | docker exec -i "$name" mysql -uroot hub
docker exec "$name" mysql -uroot hub -e "SELECT COUNT(*) AS articles FROM articles; SELECT COUNT(*) AS users FROM users; SELECT COUNT(*) AS actions FROM actions; CHECK TABLE users, articles, actions, follows, outbox;"
