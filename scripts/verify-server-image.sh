#!/usr/bin/env bash
set -euo pipefail

database_admin="${DATABASE_USER:-bincang}"
database_name="bincang_release_validation_$$"
database_user="bincang_release_$$"
database_password="Bincang-release-smoke-2026-$$"
redis_database="${RELEASE_REDIS_DATABASE:-14}"
server_port="${RELEASE_SERVER_PORT:-8095}"
image_tag="bincang-server:release-smoke-$$"
container_name="bincang-server-release-smoke-$$"
metrics_token="bincang-release-metrics-token-1234567890"

cleanup() {
  docker rm --force "$container_name" >/dev/null 2>&1 || true
  docker image rm "$image_tag" >/dev/null 2>&1 || true
  docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null 2>&1 || true
  docker compose exec -T postgres dropdb --if-exists -U "$database_admin" "$database_name" >/dev/null 2>&1 || true
  docker compose exec -T postgres dropuser --if-exists -U "$database_admin" "$database_user" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

if curl --silent --fail "http://127.0.0.1:$server_port/health/live" >/dev/null 2>&1; then
  echo "Release-smoke port $server_port is already in use" >&2
  exit 1
fi

docker compose exec -T postgres psql -U "$database_admin" -d postgres -v ON_ERROR_STOP=1 \
  -c "CREATE ROLE $database_user LOGIN PASSWORD '$database_password'" >/dev/null
docker compose exec -T postgres createdb -U "$database_admin" -O "$database_user" "$database_name"
docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null

docker build --file server/Dockerfile --tag "$image_tag" .

configured_user="$(docker image inspect --format '{{.Config.User}}' "$image_tag")"
if [[ "$configured_user" != "10001:10001" ]]; then
  echo "Server image must run as 10001:10001; received $configured_user" >&2
  exit 1
fi

docker run --detach --rm \
  --name "$container_name" \
  --add-host host.docker.internal:host-gateway \
  --publish "127.0.0.1:$server_port:8081" \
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
  --env JWT_SECRET=bincang-release-smoke-jwt-secret-1234567890 \
  --env TURN_SHARED_SECRET=bincang-release-smoke-turn-secret-123456789 \
  --env TURN_HOST=turn.example.test \
  --env TURN_PORT=3478 \
  --env TURN_TLS_PORT=5349 \
  --env TURN_REALM=bincang.example.test \
  --env ALLOWED_ORIGINS=https://app.example.test \
  --env WEB_COOKIE_SECURE=true \
  --env "METRICS_BEARER_TOKEN=$metrics_token" \
  --env SMTP_HOST=smtp.example.test \
  --env SMTP_PORT=587 \
  --env SMTP_START_TLS=true \
  --env SMTP_FROM=no-reply@example.test \
  --env WEB_APP_URL=https://app.example.test \
  --env PUSH_WEBHOOK_URL=https://push.example.test/events \
  --env PUSH_WEBHOOK_BEARER_TOKEN=bincang-release-push-token-123456 \
  --env BCRYPT_COST=10 \
  "$image_tag" >/dev/null

ready=false
for _ in $(seq 1 120); do
  if ! docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Release-smoke container stopped before becoming ready" >&2
    exit 1
  fi
  if curl --silent --fail "http://127.0.0.1:$server_port/health/ready" >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 0.25
done
if [[ "$ready" != true ]]; then
  echo "Release-smoke container did not become ready" >&2
  docker logs "$container_name" >&2
  exit 1
fi

for path in /health/live /health/ready /openapi/v1.yaml /schema/realtime-v1.json; do
  curl --silent --fail "http://127.0.0.1:$server_port$path" >/dev/null
done

unauthorized_status="$(curl --silent --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:$server_port/metrics")"
if [[ "$unauthorized_status" != "401" ]]; then
  echo "Protected metrics endpoint returned HTTP $unauthorized_status without a token" >&2
  exit 1
fi
curl --silent --fail \
  --header "Authorization: Bearer $metrics_token" \
  "http://127.0.0.1:$server_port/metrics" >/dev/null

if docker logs "$container_name" 2>&1 \
  | grep -E " (ERROR|FATAL) |java\.lang\.(OutOfMemoryError|UnsatisfiedLinkError)|Exception in thread|deadlock detected" \
  >/dev/null; then
  echo "Release-smoke container logged an error" >&2
  docker logs "$container_name" >&2
  exit 1
fi

echo "Production server image smoke passed user=$configured_user read_only=true capabilities=none metrics_auth=protected"
