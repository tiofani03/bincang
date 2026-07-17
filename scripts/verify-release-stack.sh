#!/usr/bin/env bash
set -euo pipefail

database_admin="${DATABASE_USER:-bincang}"
database_name="bincang_stack_validation_$$"
database_user="bincang_stack_$$"
database_password="Bincang-stack-smoke-2026-$$"
redis_database="${RELEASE_STACK_REDIS_DATABASE:-13}"
edge_port="${RELEASE_STACK_PORT:-8443}"
origin="https://app.example.test:$edge_port"
network_name="bincang-release-stack-$$"
server_image="bincang-server:stack-smoke-$$"
web_image="bincang-web:stack-smoke-$$"
server_container="bincang-stack-server-$$"
web_container="bincang-stack-web-$$"
edge_container="bincang-stack-edge-$$"
edge_image="bincang-edge:stack-smoke-$$"
smoke_directory="build/release-stack-smoke"
metrics_token="bincang-stack-metrics-token-1234567890"
workspace_path="$(pwd)"

cleanup() {
  exit_status=$?
  trap - EXIT INT TERM
  docker rm --force "$edge_container" "$web_container" "$server_container" >/dev/null 2>&1 || true
  docker network rm "$network_name" >/dev/null 2>&1 || true
  docker image rm "$edge_image" "$web_image" "$server_image" >/dev/null 2>&1 || true
  docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null 2>&1 || true
  docker compose exec -T postgres dropdb --if-exists -U "$database_admin" "$database_name" >/dev/null 2>&1 || true
  docker compose exec -T postgres dropuser --if-exists -U "$database_admin" "$database_user" >/dev/null 2>&1 || true
  rm -rf "$smoke_directory"
  exit "$exit_status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

for command in curl docker jq node openssl; do
  if ! command -v "$command" >/dev/null 2>&1; then
    echo "$command is required for the release-stack smoke" >&2
    exit 1
  fi
done

if curl --silent --insecure --fail "https://127.0.0.1:$edge_port/health/live" >/dev/null 2>&1; then
  echo "Release-stack port $edge_port is already in use" >&2
  exit 1
fi

mkdir -p "$smoke_directory/certs"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 \
  -subj /CN=app.example.test \
  -addext subjectAltName=DNS:app.example.test,IP:127.0.0.1 \
  -keyout "$smoke_directory/certs/tls.key" \
  -out "$smoke_directory/certs/tls.crt" >/dev/null 2>&1
chmod 644 "$smoke_directory/certs/tls.key" "$smoke_directory/certs/tls.crt"
mkdir -p "$smoke_directory/edge-context"
cp deploy/release-edge/nginx.conf "$smoke_directory/edge-context/nginx.conf"
cp "$smoke_directory/certs/tls.crt" "$smoke_directory/edge-context/tls.crt"
cp "$smoke_directory/certs/tls.key" "$smoke_directory/edge-context/tls.key"

docker compose exec -T postgres psql -U "$database_admin" -d postgres -v ON_ERROR_STOP=1 \
  -c "CREATE ROLE $database_user LOGIN PASSWORD '$database_password'" >/dev/null
docker compose exec -T postgres createdb -U "$database_admin" -O "$database_user" "$database_name"
docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null

docker build --file server/Dockerfile --tag "$server_image" .
docker build --file app/webApp/Dockerfile --tag "$web_image" .
docker build --file "$workspace_path/deploy/release-edge/Dockerfile.smoke" \
  --tag "$edge_image" "$smoke_directory/edge-context"
docker network create "$network_name" >/dev/null

docker run --detach \
  --name "$server_container" \
  --network "$network_name" \
  --network-alias server \
  --add-host host.docker.internal:host-gateway \
  --read-only \
  --tmpfs /tmp:rw,exec,nosuid,nodev,size=16m \
  --cap-drop ALL \
  --security-opt no-new-privileges:true \
  --memory 768m \
  --env APP_ENV=production \
  --env SERVER_PORT=8081 \
  --env "DATABASE_URL=jdbc:postgresql://host.docker.internal:5433/$database_name" \
  --env "DATABASE_USER=$database_user" \
  --env "DATABASE_PASSWORD=$database_password" \
  --env DATABASE_POOL_SIZE=6 \
  --env "REDIS_URL=redis://host.docker.internal:6379/$redis_database" \
  --env JWT_SECRET=bincang-stack-smoke-jwt-secret-123456789012 \
  --env TURN_SHARED_SECRET=bincang-stack-smoke-turn-secret-12345678901 \
  --env TURN_HOST=turn.example.test \
  --env TURN_PORT=3478 \
  --env TURN_TLS_PORT=5349 \
  --env TURN_REALM=bincang.example.test \
  --env "ALLOWED_ORIGINS=$origin" \
  --env WEB_COOKIE_SECURE=true \
  --env "METRICS_BEARER_TOKEN=$metrics_token" \
  --env SMTP_HOST=smtp.example.test \
  --env SMTP_PORT=587 \
  --env SMTP_START_TLS=true \
  --env SMTP_FROM=no-reply@example.test \
  --env "WEB_APP_URL=$origin" \
  --env EMAIL_POLL_INTERVAL_MILLIS=60000 \
  --env PUSH_WEBHOOK_URL=https://push.example.test/events \
  --env PUSH_WEBHOOK_BEARER_TOKEN=bincang-stack-push-token-12345678 \
  --env PUSH_POLL_INTERVAL_MILLIS=60000 \
  --env BCRYPT_COST=10 \
  "$server_image" >/dev/null

docker run --detach \
  --name "$web_container" \
  --network "$network_name" \
  --network-alias web \
  --read-only \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=16m \
  --cap-drop ALL \
  --security-opt no-new-privileges:true \
  --memory 128m \
  "$web_image" >/dev/null

docker run --detach \
  --name "$edge_container" \
  --network "$network_name" \
  --publish "127.0.0.1:$edge_port:8443" \
  --user 101:101 \
  --read-only \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=16m \
  --cap-drop ALL \
  --security-opt no-new-privileges:true \
  --memory 128m \
  "$edge_image" >/dev/null

secure_curl() {
  curl --silent --show-error --cacert "$smoke_directory/certs/tls.crt" --noproxy '*' \
    --resolve "app.example.test:$edge_port:127.0.0.1" "$@"
}

ready=false
for _ in $(seq 1 120); do
  for container in "$server_container" "$web_container" "$edge_container"; do
    if [[ "$(docker container inspect --format '{{.State.Running}}' "$container" 2>/dev/null || true)" != "true" ]]; then
      echo "Release-stack container $container stopped before the stack became ready" >&2
      docker logs "$server_container" >&2 || true
      docker logs "$web_container" >&2 || true
      docker logs "$edge_container" >&2 || true
      exit 1
    fi
  done
  if secure_curl --fail "$origin/health/ready" >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 0.25
done
if [[ "$ready" != true ]]; then
  echo "Release stack did not become ready" >&2
  docker logs "$server_container" >&2
  docker logs "$edge_container" >&2
  exit 1
fi

secure_curl --fail --dump-header "$smoke_directory/web.headers" \
  "$origin/conversations/deep-link" >"$smoke_directory/web.html"
grep -F '<title>Bincang</title>' "$smoke_directory/web.html" >/dev/null \
  || { echo "SPA deep link did not return the Bincang shell" >&2; exit 1; }
grep -i '^content-security-policy:' "$smoke_directory/web.headers" >/dev/null \
  || { echo "Web response is missing Content-Security-Policy" >&2; exit 1; }
grep -i '^strict-transport-security:' "$smoke_directory/web.headers" >/dev/null \
  || { echo "HTTPS edge response is missing Strict-Transport-Security" >&2; exit 1; }

secure_curl --request OPTIONS --dump-header "$smoke_directory/preflight.headers" --output /dev/null \
  --header "Origin: $origin" \
  --header 'Access-Control-Request-Method: POST' \
  --header 'Access-Control-Request-Headers: content-type' \
  "$origin/v1/auth/register"
grep -i "^access-control-allow-origin: $origin" "$smoke_directory/preflight.headers" >/dev/null \
  || { echo "CORS preflight did not allow the configured HTTPS origin" >&2; exit 1; }

register_status="$(secure_curl --output "$smoke_directory/register.json" \
  --dump-header "$smoke_directory/register.headers" \
  --cookie-jar "$smoke_directory/cookies.txt" \
  --write-out '%{http_code}' \
  --request POST \
  --header "Origin: $origin" \
  --header 'Content-Type: application/json' \
  --data "{\"email\":\"stack-$$@example.test\",\"password\":\"Bincang-stack-2026!\",\"displayName\":\"Stack Smoke\",\"platform\":\"WEB\"}" \
  "$origin/v1/auth/register")"
if [[ "$register_status" != "201" ]]; then
  echo "Same-origin registration returned HTTP $register_status" >&2
  cat "$smoke_directory/register.json" >&2
  exit 1
fi
jq -e '.refreshToken == "" and (.accessToken | length > 20)' "$smoke_directory/register.json" >/dev/null
grep -i '^set-cookie: bincang_refresh=' "$smoke_directory/register.headers" >/dev/null \
  || { echo "WEB registration did not issue the refresh cookie" >&2; exit 1; }
grep -i '^set-cookie: .*HttpOnly' "$smoke_directory/register.headers" >/dev/null \
  || { echo "WEB refresh cookie is missing HttpOnly" >&2; exit 1; }
grep -i '^set-cookie: .*Secure' "$smoke_directory/register.headers" >/dev/null \
  || { echo "WEB refresh cookie is missing Secure" >&2; exit 1; }
grep -i '^set-cookie: .*SameSite=Lax' "$smoke_directory/register.headers" >/dev/null \
  || { echo "WEB refresh cookie is missing SameSite=Lax" >&2; exit 1; }

refresh_status="$(secure_curl --output "$smoke_directory/refresh.json" \
  --cookie "$smoke_directory/cookies.txt" \
  --cookie-jar "$smoke_directory/cookies.txt" \
  --write-out '%{http_code}' \
  --request POST \
  --header "Origin: $origin" \
  --header 'Content-Type: application/json' \
  --data '{}' \
  "$origin/v1/auth/refresh")"
if [[ "$refresh_status" != "200" ]]; then
  echo "Secure-cookie refresh returned HTTP $refresh_status" >&2
  cat "$smoke_directory/refresh.json" >&2
  exit 1
fi
access_token="$(jq -r '.accessToken' "$smoke_directory/refresh.json")"

secure_curl --fail --request POST \
  --header "Authorization: Bearer $access_token" \
  "$origin/v1/realtime/ticket" >"$smoke_directory/ticket.json"
ticket="$(jq -r '.ticket' "$smoke_directory/ticket.json")"
NODE_EXTRA_CA_CERTS="$workspace_path/$smoke_directory/certs/tls.crt" \
RELEASE_STACK_WEBSOCKET_URL="wss://127.0.0.1:$edge_port/v1/realtime?ticket=$ticket" \
node scripts/release-stack-smoke.mjs

for container in "$server_container" "$web_container" "$edge_container"; do
  if docker logs "$container" 2>&1 \
    | grep -E " (ERROR|FATAL) |java\.lang\.(OutOfMemoryError|UnsatisfiedLinkError)|\[emerg\]|\[alert\]|\[crit\]|Exception in thread|deadlock detected" \
    >/dev/null; then
    echo "Release-stack container $container logged a fatal error" >&2
    docker logs "$container" >&2
    exit 1
  fi
done

echo "HTTPS release-stack smoke passed same_origin_cookie=true wss_upgrade=true spa_edge=true"
