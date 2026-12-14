#!/usr/bin/env bash
set -euo pipefail

# Local/CI fixtures only. This script accepts no external database or storage location.
workspace=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/invitemagic-ci.XXXXXXXX")
suffix=$(tr -d '-' </proc/sys/kernel/random/uuid)
db_image=mysql:8.4.11@sha256:0f51e63e537a1f176423fa03ef559aabe6fa4372a53160a44bc7e75da7d15364
backend_image="invitemagic-backend:$suffix"
frontend_image="invitemagic-frontend:$suffix"
db=
backend=
frontend=
network=
logdir="${CI_ARTIFACT_DIR:-target/backend-diagnostics}"
mkdir -p "$logdir"
log_index=0

cleanup() {
    for container in "$frontend" "$backend" "$db"; do
        if [[ -n "$container" ]]; then docker rm -fv "$container" >/dev/null || true; fi
    done
    if [[ -n "$network" ]]; then docker network rm "$network" >/dev/null || true; fi
    docker image rm "$backend_image" "$frontend_image" >/dev/null 2>&1 || true
    rm -rf -- "$workspace"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

run_logged() {
    local label=$1
    shift
    printf '%s\n' "$label"
    log_index=$((log_index+1))
    local log="$logdir/$(printf '%02d' "$log_index").log"
    printf '%s\n' "$label" >"$log"
    if ! "$@" 2>&1 | sed -E \
        -e 's#(Bearer )[A-Za-z0-9._-]+#\1[redacted]#g' \
        -e 's#(/api/v1/public/(invitations|guests|shares)/)[A-Za-z0-9_-]{43}#\1[redacted]#g' >>"$log"; then
        printf '%s failed. See backend-diagnostics artifact log %02d.\n' "$label" "$log_index" >&2
        return 1
    fi
}

wait_for() {
    local label=$1
    shift
    for ((attempt = 0; attempt < 60; attempt++)); do
        if "$@" >/dev/null 2>&1; then return 0; fi
        sleep 2
    done
    printf 'Timed out waiting for %s\n' "$label" >&2
    return 1
}

mkdir "$workspace/java"
export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=\"$workspace/java\""
export INVITEMAGIC_TEST_MYSQL_DATADIR="/invitemagic-ci-$suffix"
export SPRING_DATASOURCE_USERNAME=root
export SPRING_DATASOURCE_PASSWORD=disposable-ci-mysql-fixture
export INVITEMAGIC_VIDEO_TEST_FFMPEG=$(command -v ffmpeg)
export INVITEMAGIC_VIDEO_TEST_FFPROBE=$(command -v ffprobe)
run_logged 'Identify and verify the FFmpeg toolchain' bash -ec '
    test -x "$INVITEMAGIC_VIDEO_TEST_FFMPEG"
    test -x "$INVITEMAGIC_VIDEO_TEST_FFPROBE"
    "$INVITEMAGIC_VIDEO_TEST_FFMPEG" -version
    "$INVITEMAGIC_VIDEO_TEST_FFPROBE" -version
'

network=$(docker network create "invitemagic-ci-$suffix")
db=$(docker run -d --network "$network" --network-alias mysql \
    -p 127.0.0.1::3306 --tmpfs "$INVITEMAGIC_TEST_MYSQL_DATADIR:rw,size=1g" \
    -e MYSQL_ROOT_PASSWORD="$SPRING_DATASOURCE_PASSWORD" -e MYSQL_ROOT_HOST=% \
    "$db_image" --datadir="$INVITEMAGIC_TEST_MYSQL_DATADIR" --mysqlx=OFF)
db_address=$(docker port "$db" 3306/tcp)
[[ "$db_address" =~ ^127\.0\.0\.1:([0-9]+)$ ]]
export INVITEMAGIC_TEST_MYSQL_PORT="${BASH_REMATCH[1]}"
wait_for 'MySQL TCP listener' docker exec "$db" mysqladmin --protocol=tcp -h 127.0.0.1 ping --silent

run_logged 'Compile Java 25 test harness and resolve its classpath' bash ./mvnw -B -ntp -DskipTests test-compile \
    dependency:build-classpath "-Dmdep.outputFile=$workspace/classpath"
classpath="target/test-classes:target/classes:$(cat "$workspace/classpath")"

run_logged 'Verify MySQL identity and migrate the regression fixture' java -cp "$classpath" \
    com.invitemagic.database.BootstrapTestDatabase "$workspace/test-url"
export SPRING_DATASOURCE_URL
SPRING_DATASOURCE_URL=$(cat "$workspace/test-url")

timestamp=$(git show -s --format=%cI HEAD)
run_logged 'Run the complete backend suite and package the verified jar' bash ./mvnw -B -ntp \
    -DfailIfNoTests=true -Dvideo.requireEncoder=true "-Dproject.build.outputTimestamp=$timestamp" verify

run_logged 'Verify MySQL identity and migrate a separate smoke fixture' java -cp "$classpath" \
    com.invitemagic.database.BootstrapTestDatabase "$workspace/smoke-url"
smoke_url=$(cat "$workspace/smoke-url")
[[ "$smoke_url" =~ ^jdbc:mysql://127\.0\.0\.1:[0-9]+/(invite_task6_fixture_[0-9a-f]{32})\?serverTimezone=UTC$ ]]
smoke_schema="${BASH_REMATCH[1]}"

run_logged 'Build the backend image from the tested jar' docker build --tag "$backend_image" .
run_logged 'Build the frontend image from the npm lockfile' docker build --tag "$frontend_image" frontend

frontend=$(docker run -d --network "$network" -p 127.0.0.1::8080 \
    --read-only --tmpfs /tmp:rw,nosuid,nodev,size=256m "$frontend_image")
frontend_ip=$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$frontend")
[[ "$frontend_ip" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]]
run_logged 'Validate the frontend Nginx configuration' docker exec "$frontend" nginx -t

backend=$(docker run -d --network "$network" --network-alias backend -p 127.0.0.1::8080 \
    --read-only --tmpfs /tmp:rw,nosuid,nodev \
    --tmpfs /var/lib/invitemagic/assets:rw,nosuid,nodev,uid=10001,gid=10001,mode=0700,size=128m \
    --tmpfs /var/lib/invitemagic/legacy:ro,nosuid,nodev,uid=10001,gid=10001,mode=0500 \
    -e INVITEMAGIC_ASSET_ROOT=/var/lib/invitemagic/assets \
    -e INVITEMAGIC_LEGACY_ROOT=/var/lib/invitemagic/legacy \
    -e INVITEMAGIC_LEGACY_ORIGINAL_ROOT=/var/lib/invitemagic/legacy \
    -e INVITEMAGIC_JDBC_URL="jdbc:mysql://mysql:3306/$smoke_schema?serverTimezone=UTC" \
    -e INVITEMAGIC_DB_USERNAME="$SPRING_DATASOURCE_USERNAME" \
    -e INVITEMAGIC_DB_PASSWORD="$SPRING_DATASOURCE_PASSWORD" \
    -e INVITEMAGIC_TRUSTED_PROXY_ADDRESSES="$frontend_ip" \
    -e APP_VIDEO_ENABLED=true \
    -e INVITEMAGIC_JWT_SECRET="$(openssl rand -base64 32)" \
    "$backend_image")
frontend_address=$(docker port "$frontend" 8080/tcp)
backend_address=$(docker port "$backend" 8080/tcp)
[[ "$frontend_address" =~ ^127\.0\.0\.1:[0-9]+$ && "$backend_address" =~ ^127\.0\.0\.1:[0-9]+$ ]]
origin="http://$frontend_address"
wait_for 'backend readiness' docker exec "$backend" invitemagic-health readiness 200
wait_for 'frontend HTTP' curl -fsS --max-time 5 "$origin/"
docker exec "$backend" invitemagic-health liveness 200
run_logged 'Verify video readiness in the non-root backend image' docker exec "$backend" invitemagic-health video 200
curl -fsS --max-time 10 "$origin/" >"$workspace/index"
curl -fsS --max-time 10 "$origin/invitations/1/edit" >"$workspace/route"
cmp "$workspace/index" "$workspace/route"
curl -fsS --max-time 10 -D "$workspace/spa-headers" "$origin/checkout/synthetic" -o /dev/null
grep -qi "^Content-Security-Policy:.*object-src 'none'" "$workspace/spa-headers"
grep -qi '^Content-Security-Policy:.*checkout.razorpay.com' "$workspace/spa-headers"
curl -fsS --max-time 10 -D "$workspace/guest-headers" "$origin/g/synthetic" -o /dev/null
grep -qi "^Content-Security-Policy:.*script-src 'self';" "$workspace/guest-headers"
grep -qi '^Referrer-Policy: no-referrer' "$workspace/guest-headers"
! grep -qi '^Content-Security-Policy:.*razorpay.com' "$workspace/guest-headers"
curl -fsS --max-time 10 "$origin/app.js" >"$workspace/app.js"
[[ -s "$workspace/app.js" ]]
curl -fsS --max-time 15 "$origin/api/v1/templates" >"$workspace/templates"
grep -q ROYAL_GOLD "$workspace/templates"
curl -fsS --max-time 25 "$origin/api/v1/templates/ROYAL_GOLD/preview" >"$workspace/preview"
[[ -s "$workspace/preview" ]]

status() { curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$@"; }
[[ "$(status "$origin/actuator/health/readiness")" == 404 ]]
[[ "$(status "http://$backend_address/actuator/health/readiness")" == 401 ]]
[[ "$(status "$origin/api/v1/me")" == 401 ]]
[[ "$(status -D "$workspace/wedding-headers" "$origin/w/unpublished-smoke")" == 404 ]]
grep -qi '^X-Robots-Tag: noindex, nofollow' "$workspace/wedding-headers"
[[ "$(status "$origin/api/v1/public/weddings/unpublished-smoke")" == 404 ]]
curl -fsS --max-time 10 "$origin/api/v1/public/wedding-fonts/v1/lora.ttf" >"$workspace/wedding-font"
[[ -s "$workspace/wedding-font" ]]
[[ "$(status -H "Origin: $origin" -H 'Content-Type: application/json' -d '{}' "$origin/api/v1/auth/login")" == 400 ]]
photo_route="$origin/api/v1/studio/drafts/00000000-0000-4000-8000-000000000001/photos"
truncate -s 10485760 "$workspace/photo-edge-body"
[[ "$(status -H 'Content-Type: application/octet-stream' --data-binary "@$workspace/photo-edge-body" "$photo_route")" == 401 ]]
truncate -s 10485761 "$workspace/photo-edge-body"
[[ "$(status -H 'Content-Type: application/octet-stream' --data-binary "@$workspace/photo-edge-body" "$photo_route")" == 413 ]]
truncate -s 3145729 "$workspace/photo-edge-body"
[[ "$(status -H 'Content-Type: application/json' --data-binary "@$workspace/photo-edge-body" "$origin/api/v1/auth/login")" == 413 ]]
printf '%s\n' 'SPA fallback, proxy, rendering, private API, and management boundary passed.'

docker exec --user 0:0 "$backend" chmod 0500 /var/lib/invitemagic/assets
wait_for 'readiness to fail with an unwritable managed mount' docker exec "$backend" invitemagic-health readiness 503
docker exec "$backend" invitemagic-health liveness 200
docker exec --user 0:0 "$backend" chmod 0700 /var/lib/invitemagic/assets
wait_for 'readiness recovery after restoring fixture permissions' docker exec "$backend" invitemagic-health readiness 200
printf '%s\n' 'Readiness failed with an unwritable managed mount and recovered after permission restoration.'

docker stop -t 30 "$db" >/dev/null
wait_for 'readiness to fail without MySQL' docker exec "$backend" invitemagic-health readiness 503
docker exec "$backend" invitemagic-health liveness 200
docker stop -t 45 "$backend" >/dev/null
printf '%s\n' 'Readiness failed without MySQL and liveness stayed up.'
