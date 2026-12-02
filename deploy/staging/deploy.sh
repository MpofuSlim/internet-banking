#!/bin/sh
# Ships online-banking to the staging box and starts or updates it. Run it from a clean checkout of
# the commit you want there (normally main):
#
#   sh deploy/staging/deploy.sh
#
# Needs the SSH alias innbucks-ticketing-staging (or OB_STAGING_HOST) and the stand-ins jar, built from
# online-banking-stand-ins (STAND_INS_JAR, default: ../online-banking-stand-ins/target beside this repo).
# Builds here because the in-house core is only in this machine's Maven repository.
set -eu

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
HOST="${OB_STAGING_HOST:-innbucks-ticketing-staging}"
STAND_INS_JAR="${STAND_INS_JAR:-$(ls "$REPO"/../online-banking-stand-ins/target/online-banking-stand-ins-*.jar 2>/dev/null | head -1)}"

# Ship only what is committed, so what runs there can always be traced to a commit.
[ -z "$(git -C "$REPO" status --porcelain)" ] || { echo "The checkout has uncommitted changes; commit or stash them first." >&2; exit 1; }
[ -n "$STAND_INS_JAR" ] && [ -f "$STAND_INS_JAR" ] || { echo "No stand-ins jar found; build online-banking-stand-ins or set STAND_INS_JAR." >&2; exit 1; }
SHA="$(git -C "$REPO" rev-parse HEAD)"

echo "Building online-banking at $SHA ..."
(cd "$REPO" && JAVA_HOME="${OB_JAVA_HOME:-$(/usr/libexec/java_home -v 17)}" sh ./mvnw -o -B -ntp -q -DskipTests clean package)

BUNDLE="$(mktemp -d)"
trap 'rm -rf "$BUNDLE"' EXIT
mkdir -p "$BUNDLE/app" "$BUNDLE/stand-ins" "$BUNDLE/db/init" "$BUNDLE/db/after-first-start" "$BUNDLE/nginx"
cp "$HERE/docker-compose.yml" "$HERE/box.sh" "$HERE/check.py" "$HERE/README.md" "$BUNDLE/"
cp "$HERE/app/Dockerfile" "$HERE/app/online-banking.yaml" "$BUNDLE/app/"
cp "$HERE/stand-ins/Dockerfile" "$BUNDLE/stand-ins/"
cp "$HERE/nginx/ib-admin-staging.conf" "$BUNDLE/nginx/"
cp "$HERE"/db/after-first-start/*.sql "$BUNDLE/db/after-first-start/"
cp "$REPO/target/online-banking.jar" "$BUNDLE/app/"
cp "$STAND_INS_JAR" "$BUNDLE/stand-ins/online-banking-stand-ins.jar"
echo "$SHA" > "$BUNDLE/VERSION"

# The audit trail script, split where it says it must be: steps 1-3 before the app first starts
# (Postgres runs db/init on an empty volume), step 4 once the app has made system_settings.
AUDIT_SQL="$REPO/docs/db/audit-trail.sql"
awk '/^-- STEP 1 /{on=1} /^-- STEP 4 /{on=0} on' "$AUDIT_SQL" > "$BUNDLE/db/init/01-audit-trail-steps-1-3.sql"
awk '/^-- STEP 4 /{on=1} /^-- STEP 5 /{on=0} on' "$AUDIT_SQL" > "$BUNDLE/db/after-first-start/10-audit-enabled.sql"
grep -q 'PARTITION BY RANGE' "$BUNDLE/db/init/01-audit-trail-steps-1-3.sql" \
  && grep -q "'AUDIT_ENABLED'" "$BUNDLE/db/after-first-start/10-audit-enabled.sql" \
  || { echo "docs/db/audit-trail.sql no longer splits at its STEP markers; fix deploy.sh." >&2; exit 1; }

echo "Uploading to $HOST ..."
tar -C "$BUNDLE" -czf - . | ssh "$HOST" 'mkdir -p ~/internet-banking && tar -xzf - -C ~/internet-banking'
ssh "$HOST" 'sh ~/internet-banking/box.sh up'
