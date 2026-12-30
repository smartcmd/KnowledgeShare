#!/usr/bin/env bash
# Exercise the real Lua script in a dedicated throwaway Redis process.
set -euo pipefail
cd "$(dirname "$0")/.."
name="hub-projection-$$"
docker run -d --name "$name" --network none --memory=100m \
 -v "$PWD/src/main/resources/project.lua:/project.lua:ro" redis:7.4-alpine >/dev/null
trap 'docker stop -t 5 "$name" >/dev/null && docker container rm -v "$name" >/dev/null' EXIT
redis() { docker exec "$name" redis-cli --raw "$@"; }
for i in $(seq 1 15); do if redis ping 2>/dev/null | grep -q PONG; then break; fi; sleep 1; done
project() { redis --eval /project.lua 'hub:{999}:' , "$@" | paste -sd ',' -; }
data=()
for uid in $(seq 1 10); do data+=("$uid" like 1 1); done
test "$(project reset "${data[@]}")" = '10,0'
test "$(project apply 8193 like 1 1 8193 save 1 1)" = '11,1'
test "$(redis STRLEN 'hub:{999}:counts')" = '12'
redis DEL 'hub:{999}:counts' >/dev/null
test "$(project apply 8193 like 1 1)" = '11,1'
redis SET 'hub:{999}:counts' bad >/dev/null
test "$(project apply 8193 like 2 0 8193 like 1 1)" = '10,1'
redis DEL 'hub:{999}:save:1' >/dev/null
test "$(project apply)" = '-1,-1'
echo "Shard boundary, deduplication, out-of-order delivery, repair and missing shard OK"
