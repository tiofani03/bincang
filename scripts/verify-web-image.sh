#!/usr/bin/env bash
set -euo pipefail

server_port="${WEB_RELEASE_SERVER_PORT:-8096}"
image_tag="bincang-web:release-smoke-$$"
container_name="bincang-web-release-smoke-$$"
smoke_directory="build/web-image-smoke"

cleanup() {
  docker rm --force "$container_name" >/dev/null 2>&1 || true
  docker image rm "$image_tag" >/dev/null 2>&1 || true
  rm -rf "$smoke_directory"
}
trap cleanup EXIT INT TERM

if curl --silent --fail "http://127.0.0.1:$server_port/healthz" >/dev/null 2>&1; then
  echo "Web release-smoke port $server_port is already in use" >&2
  exit 1
fi

docker build --file app/webApp/Dockerfile --tag "$image_tag" .

configured_user="$(docker image inspect --format '{{.Config.User}}' "$image_tag")"
if [[ "$configured_user" != "101:101" ]]; then
  echo "Web image must run as 101:101; received $configured_user" >&2
  exit 1
fi

docker run --detach --rm \
  --name "$container_name" \
  --publish "127.0.0.1:$server_port:8080" \
  --read-only \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=16m \
  --cap-drop ALL \
  --security-opt no-new-privileges:true \
  --memory 128m \
  "$image_tag" >/dev/null

ready=false
for _ in $(seq 1 80); do
  if ! docker container inspect "$container_name" >/dev/null 2>&1; then
    echo "Web release-smoke container stopped before becoming ready" >&2
    exit 1
  fi
  if [[ "$(curl --silent "http://127.0.0.1:$server_port/healthz")" == "ok" ]]; then
    ready=true
    break
  fi
  sleep 0.25
done
if [[ "$ready" != true ]]; then
  echo "Web release-smoke container did not become ready" >&2
  docker logs "$container_name" >&2
  exit 1
fi

mkdir -p "$smoke_directory"
curl --silent --fail --dump-header "$smoke_directory/index.headers" \
  "http://127.0.0.1:$server_port/" >"$smoke_directory/index.html"
grep -F '<title>Bincang</title>' "$smoke_directory/index.html" >/dev/null
grep -i '^content-security-policy:' "$smoke_directory/index.headers" >/dev/null
grep -i '^x-content-type-options: nosniff' "$smoke_directory/index.headers" >/dev/null
grep -i '^cache-control: no-store' "$smoke_directory/index.headers" >/dev/null

curl --silent --fail --dump-header "$smoke_directory/spa.headers" \
  "http://127.0.0.1:$server_port/conversations/smoke" >"$smoke_directory/spa.html"
grep -F '<title>Bincang</title>' "$smoke_directory/spa.html" >/dev/null
grep -i '^cache-control: no-store' "$smoke_directory/spa.headers" >/dev/null

asset_path="$(grep -o '/assets/[^" ]*\.js' "$smoke_directory/index.html" | head -n 1)"
if [[ -z "$asset_path" ]]; then
  echo "Built web index does not reference a JavaScript asset" >&2
  exit 1
fi
curl --silent --fail --output /dev/null --dump-header "$smoke_directory/asset.headers" \
  "http://127.0.0.1:$server_port$asset_path"
grep -i '^cache-control: public, max-age=31536000, immutable' "$smoke_directory/asset.headers" >/dev/null

missing_status="$(curl --silent --output /dev/null --write-out '%{http_code}' \
  "http://127.0.0.1:$server_port/assets/missing.js")"
if [[ "$missing_status" != "404" ]]; then
  echo "Missing immutable asset returned HTTP $missing_status instead of 404" >&2
  exit 1
fi

if docker logs "$container_name" 2>&1 \
  | grep -E "\[emerg\]|\[alert\]|\[crit\]|segmentation fault|out of memory" \
  >/dev/null; then
  echo "Web release-smoke container logged a fatal error" >&2
  docker logs "$container_name" >&2
  exit 1
fi

echo "Production web image smoke passed user=$configured_user spa_fallback=true immutable_assets=true security_headers=true"
