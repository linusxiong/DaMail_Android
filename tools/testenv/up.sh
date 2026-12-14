#!/usr/bin/env sh
# Start the local test instance at http://127.0.0.1:18787
set -eu
cd "$(dirname "$0")"
[ -f .env ] || printf 'MASTER_KEY=%s\n' "$(openssl rand -hex 32)" > .env
docker compose up -d
# GreenMail lives in the app's network namespace. If the app container (re)started after GreenMail,
# GreenMail is stuck in the old namespace: restart it (its mailboxes are in memory; reseed afterwards).
app_started=$(docker inspect -f '{{.State.StartedAt}}' damail-testenv-app-1)
mail_started=$(docker inspect -f '{{.State.StartedAt}}' damail-testenv-greenmail-1)
if [ "$app_started" \> "$mail_started" ]; then
  docker restart damail-testenv-greenmail-1 >/dev/null
  echo "GreenMail re-attached; run seed.py --mail (and seed_reader.py) to repopulate."
fi
