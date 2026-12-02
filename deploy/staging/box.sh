#!/bin/sh
# Runs ON the staging box, from the folder deploy.sh uploads to (~/internet-banking).
#
#   sh box.sh up      create the secrets if missing, build the images, start or update everything
#
# Secrets live in .env beside this script (mode 600) and are made here, on the box, the first time.
# Nothing prints them. Read one with:  grep OB_ADMIN_PASSWORD ~/internet-banking/.env
set -eu
cd "$(dirname "$0")"

[ "${1:-}" = "up" ] || { echo "usage: sh box.sh up" >&2; exit 2; }

umask 077
if [ ! -f .env ]; then
  secret() { openssl rand -base64 48 | tr -d '/+=\n' | cut -c1-32; }
  {
    echo "OB_DB_PASSWORD=$(secret)"
    echo "OB_ADMIN_PASSWORD=$(secret)"
    echo "MAILPIT_UI_PASSWORD=$(secret)"
  } > .env
  echo "Made new secrets in $(pwd)/.env"
fi

# The mail catcher's password file holds a hash, never the password itself.
if [ ! -s mailpit-users ]; then
  pw=$(sed -n 's/^MAILPIT_UI_PASSWORD=//p' .env)
  printf 'staff:%s\n' "$(printf '%s' "$pw" | openssl passwd -apr1 -stdin)" > mailpit-users
  unset pw
  chmod 644 mailpit-users
fi

export APP_TAG STAND_INS_TAG
APP_TAG=$(cat VERSION)
STAND_INS_TAG=$(sha256sum stand-ins/online-banking-stand-ins.jar | cut -c1-12)

# Built with plain "docker build": this Compose (v5) builds only with buildx 0.17 or later, and the
# box has 0.12, which the other stacks here rely on. Compose then only runs the images.
docker build -q -t "internet-banking/online-banking:$APP_TAG" app
docker build -q -t "internet-banking/stand-ins:$STAND_INS_TAG" stand-ins
docker compose up -d --no-build --remove-orphans

echo "Waiting for the app to report UP ..."
i=0
until curl -fsS -m 5 http://127.0.0.1:16095/actuator/health 2>/dev/null | grep -q '"status":"UP"'; do
  i=$((i + 1))
  if [ "$i" -ge 60 ]; then
    echo "The app did not report UP within 5 minutes. Look at: docker compose logs --tail 200 app" >&2
    exit 1
  fi
  sleep 5
done

# Once, after the very first start: the steps that need the app's own tables (audit switch, the
# first admin's email). The app caches users, so it is restarted afterwards.
if [ ! -f .first-start-done ]; then
  for f in db/after-first-start/*.sql; do
    echo "Running $f"
    docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U online_banking -d online_banking < "$f"
  done
  docker compose restart app
  i=0
  until curl -fsS -m 5 http://127.0.0.1:16095/actuator/health 2>/dev/null | grep -q '"status":"UP"'; do
    i=$((i + 1)); [ "$i" -lt 60 ] || { echo "The app did not come back UP." >&2; exit 1; }
    sleep 5
  done
  touch .first-start-done
fi

echo "UP: online-banking $(cat VERSION)"
