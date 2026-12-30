#!/bin/sh
set -eu
umask 077
if [ ! -e .env ]; then
  for key in MYSQL_ROOT_PASSWORD MYSQL_PASSWORD CANAL_PASSWORD; do
    echo "$key=$(openssl rand -hex 15)"
  done > .env
fi
if [ ! -e .env.app ]; then
  echo "ADMIN_PASSWORD=$(openssl rand -hex 15)" >.env.app
  cat .env.example >>.env.app
fi
