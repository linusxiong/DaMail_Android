#!/usr/bin/env sh
# Start the local test instance at http://127.0.0.1:18787
set -eu
cd "$(dirname "$0")"
[ -f .env ] || printf 'MASTER_KEY=%s\n' "$(openssl rand -hex 32)" > .env
docker compose up -d
