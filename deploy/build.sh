#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sh deploy/init.sh
mkdir -p build-candidate/libs backups
chmod 700 backups
docker run --rm --memory=1650m --cpus=3 -v hubbuild:/home/gradle/.gradle \
  -v "$PWD/src":/work/src:ro -v "$PWD/build-candidate":/work/build \
  -v "$PWD/build.gradle.kts":/work/build.gradle.kts:ro \
  -v "$PWD/settings.gradle.kts":/work/settings.gradle.kts:ro \
  -w /work gradle:9.3.0-jdk21 gradle --no-daemon --max-workers=3 test bootJar
docker run --rm -v "$PWD/web":/input:ro -v "$PWD/build-candidate/frontend":/work/dist -w /work node:24-bookworm-slim sh -c 'cp -R /input/src /input/public /input/*.json /input/*.ts /input/index.html . && npm ci && npm run build'
if grep -q '^EMBED_URL=http://embed:8010' .env.app; then
  docker build -t ganhuopu-embed:1 deploy/embed
  export COMPOSE_PROFILES=internal-embedding
fi
mkdir -p build/libs web/dist
if test -s web/dist/index.html; then tar -czf backups/frontend-previous.tgz web/dist; fi
cp -R build-candidate/frontend/. web/dist/
if test -f build/libs/hub.jar; then cp -p build/libs/hub.jar backups/hub-previous.jar; fi
mv build-candidate/libs/hub.jar build/libs/hub.jar
docker compose up -d mysql kafka redis es canal
if [ "${COMPOSE_PROFILES:-}" = internal-embedding ]; then docker compose up -d embed; fi
docker compose up -d --force-recreate app
for i in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:${APP_PORT:-18630}/api/health" 2>/dev/null; then echo; exit 0; fi
  sleep 1
done
echo "Health check failed. Review docker compose logs app." >&2
exit 1
