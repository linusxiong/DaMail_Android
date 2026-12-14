#!/usr/bin/env sh
# Start the local test instance at http://127.0.0.1:18787
set -eu
cd "$(dirname "$0")"
[ -f .env ] || printf 'MASTER_KEY=%s\n' "$(openssl rand -hex 32)" > .env
docker compose up -d
# GreenMail lives in the app's network namespace; re-attach it if the app container was recreated.
if ! docker exec damail-testenv-app-1 sh -c 'nc -z 127.0.0.1 3143' 2>/dev/null; then
  docker restart damail-testenv-greenmail-1 >/dev/null
fi
