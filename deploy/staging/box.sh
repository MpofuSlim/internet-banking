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

# Real email. With MAIL_RELAY_USERNAME, MAIL_RELAY_PASSWORD (Amazon SES SMTP credentials) and
# MAIL_RELAY_TO in .env, the mail catcher also forwards emails for real:
#   MAIL_RELAY_TO=a@x.com,b@y.com  forwards only email addressed to those people, and refuses to send
#                                  anywhere else, even when someone releases a caught email by hand;
#   MAIL_RELAY_TO=*                forwards email to ANY address (clients created on staging get their
#                                  welcome and profile emails), except made-up test domains, which are
#                                  never sent so SES does not collect bounces.
# If any of the three is missing, nothing leaves the box.
env_value() { sed -n "s/^$1=//p" .env | tail -1; }
export MAIL_RELAY_CONFIG="" MAIL_RELAY_MATCHING=""
MAIL_RELAY_BLOCKED='(?i)(@example[.](com|net|org)|[.](test|invalid|example|localhost|local))$'
: > mailpit-relay.yaml
if [ -n "$(env_value MAIL_RELAY_USERNAME)" ] && [ -n "$(env_value MAIL_RELAY_PASSWORD)" ] && [ -n "$(env_value MAIL_RELAY_TO)" ]; then
  if [ "$(env_value MAIL_RELAY_TO | tr -d ' ')" = "*" ]; then
    MAIL_RELAY_MATCHING="@"
  else
    MAIL_RELAY_MATCHING="^($(env_value MAIL_RELAY_TO | tr ',' '\n' | sed 's/^ *//; s/ *$//; /^$/d; s/[.]/\\./g' | paste -sd'|' -))\$"
  fi
  {
    echo "host: ${MAIL_RELAY_HOST:-email-smtp.eu-west-1.amazonaws.com}"
    echo "port: ${MAIL_RELAY_PORT:-587}"
    echo "starttls: true"
    echo "auth: plain"
    echo "username: '$(env_value MAIL_RELAY_USERNAME)'"
    echo "password: '$(env_value MAIL_RELAY_PASSWORD)'"
    echo "allowed-recipients: '$MAIL_RELAY_MATCHING'"
    # Mailpit applies this to automatic forwarding as well as to a release by hand.
    echo "blocked-recipients: '$MAIL_RELAY_BLOCKED'"
  } > mailpit-relay.yaml
  MAIL_RELAY_CONFIG=/etc/mailpit/relay.yaml
  if [ "$MAIL_RELAY_MATCHING" = "@" ]; then
    echo "Real email is on for every address except made-up test domains"
  else
    echo "Real email is on for: $(env_value MAIL_RELAY_TO)"
  fi
fi

export APP_TAG STAND_INS_TAG
APP_TAG=$(cat VERSION)
STAND_INS_TAG=$(sha256sum stand-ins/online-banking-stand-ins.jar | cut -c1-12)

# Built with plain "docker build": this Compose (v5) builds only with buildx 0.17 or later, and the
# box has 0.12, which the other stacks here rely on. Compose then only runs the images.
docker build -q -t "internet-banking/online-banking:$APP_TAG" app
docker build -q -t "internet-banking/stand-ins:$STAND_INS_TAG" stand-ins
docker compose up -d --no-build --remove-orphans

# Readiness, not plain health: health is UP as soon as the web server starts, a few seconds BEFORE
# the app has finished seeding (CommandLineRunner). Restarting it in that gap loses the first admin
# for good, because the app never seeds twice.
wait_until_ready() {
  i=0
  until curl -fsS -m 5 http://127.0.0.1:16095/actuator/health/readiness 2>/dev/null | grep -q '"status":"UP"'; do
    i=$((i + 1))
    if [ "$i" -ge 60 ]; then
      echo "The app was not ready within 5 minutes. Look at: docker compose logs --tail 200 app" >&2
      exit 1
    fi
    sleep 5
  done
}

echo "Waiting for the app to be ready ..."
wait_until_ready

# Once, after the very first start: the steps that need the app's own tables (audit switch, the
# first admin's email). The app caches users, so it is restarted afterwards.
if [ ! -f .first-start-done ]; then
  admins=$(docker compose exec -T postgres psql -At -U online_banking -d online_banking \
    -c "select count(*) from users" 2>/dev/null || echo 0)
  if [ "${admins:-0}" -lt 1 ]; then
    echo "The app started but made no admin. Look at: docker compose logs app | grep -i admin" >&2
    exit 1
  fi
  for f in db/after-first-start/*.sql; do
    echo "Running $f"
    docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U online_banking -d online_banking < "$f"
  done
  docker compose restart app
  wait_until_ready
  touch .first-start-done
fi

echo "UP: online-banking $(cat VERSION)"
