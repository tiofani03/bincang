#!/usr/bin/env bash
set -euo pipefail

database_user="${DATABASE_USER:-bincang}"
database_password="${DATABASE_PASSWORD:-bincang_dev}"
database_name="bincang_load_validation_$$"
redis_database="${LOAD_REDIS_DATABASE:-15}"
server_port="${LOAD_SERVER_PORT:-8093}"
server_ports=("$server_port" "$((server_port + 1))")
server_pids=()
server_logs=("build/load-test/server-1.log" "build/load-test/server-2.log")

java_major() {
  "$1" -version 2>&1 | awk -F '[".]' '/version/ { print ($2 == "1" ? $3 : $2); exit }'
}

resolve_java() {
  local candidate
  for candidate in \
    "${LOAD_JAVA_HOME:-}/bin/java" \
    "${JAVA_HOME:-}/bin/java" \
    "$(command -v java 2>/dev/null || true)"; do
    if [[ "$candidate" != "/bin/java" && -x "$candidate" ]] && [[ "$(java_major "$candidate")" -ge 21 ]]; then
      echo "$candidate"
      return
    fi
  done

  local toolchain_home
  toolchain_home="$(./gradlew -q javaToolchains | awk '
    / \+ .*JDK 21 / { in_java_21 = 1; next }
    in_java_21 && /\| Location:/ {
      sub(/^.*\| Location:[[:space:]]*/, "")
      print
      exit
    }
  ')"
  if [[ -n "$toolchain_home" && -x "$toolchain_home/bin/java" ]]; then
    echo "$toolchain_home/bin/java"
    return
  fi
  echo "Java 21 runtime was not found; set LOAD_JAVA_HOME" >&2
  return 1
}

cleanup() {
  local server_pid
  for server_pid in "${server_pids[@]}"; do
    if kill -0 "$server_pid" 2>/dev/null; then
      kill "$server_pid" 2>/dev/null || true
      wait "$server_pid" 2>/dev/null || true
    fi
  done
  docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null 2>&1 || true
  docker compose exec -T postgres dropdb --if-exists -U "$database_user" "$database_name" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

for port in "${server_ports[@]}"; do
  if curl --silent --fail "http://127.0.0.1:$port/health/live" >/dev/null 2>&1; then
    echo "Load-test port $port is already in use" >&2
    exit 1
  fi
done

mkdir -p "$(dirname "${server_logs[0]}")"
docker compose exec -T postgres createdb -U "$database_user" "$database_name"
docker compose exec -T redis redis-cli -n "$redis_database" FLUSHDB >/dev/null

./gradlew :server:buildFatJar --console=plain >/dev/null
fat_jar="$(find server/build/libs -maxdepth 1 -name '*-all.jar' -print -quit)"
if [[ -z "$fat_jar" ]]; then
  echo "Server fat JAR was not produced" >&2
  exit 1
fi
java_binary="$(resolve_java)"

for index in "${!server_ports[@]}"; do
  APP_ENV=development \
  SERVER_PORT="${server_ports[$index]}" \
  DATABASE_URL="jdbc:postgresql://localhost:5433/$database_name" \
  DATABASE_USER="$database_user" \
  DATABASE_PASSWORD="$database_password" \
  DATABASE_POOL_SIZE="${LOAD_DATABASE_POOL_SIZE:-12}" \
  REDIS_URL="redis://localhost:6379/$redis_database" \
  JWT_SECRET="bincang-load-jwt-secret-at-least-32-characters" \
  TURN_SHARED_SECRET="bincang-load-turn-secret-at-least-32-characters" \
  BCRYPT_COST=10 \
  EMAIL_DELIVERY_ENABLED=false \
  "$java_binary" -jar "$fat_jar" >"${server_logs[$index]}" 2>&1 &
  server_pids+=("$!")
done

for index in "${!server_ports[@]}"; do
  ready=false
  for _ in $(seq 1 80); do
    if ! kill -0 "${server_pids[$index]}" 2>/dev/null; then
      echo "Load-test replica $((index + 1)) stopped before becoming ready" >&2
      tail -n 80 "${server_logs[$index]}" >&2
      exit 1
    fi
    if curl --silent --fail "http://127.0.0.1:${server_ports[$index]}/health/ready" >/dev/null 2>&1; then
      ready=true
      break
    fi
    sleep 0.25
  done
  if [[ "$ready" != true ]]; then
    echo "Load-test replica $((index + 1)) did not become ready" >&2
    tail -n 80 "${server_logs[$index]}" >&2
    exit 1
  fi
done

LOAD_BASE_URLS="http://127.0.0.1:${server_ports[0]},http://127.0.0.1:${server_ports[1]}" node scripts/load-test.mjs
