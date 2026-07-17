#!/usr/bin/env bash
set -euo pipefail

database_user="${DATABASE_USER:-bincang}"
database_name="${DATABASE_NAME:-bincang}"
backup_directory="${1:-build/backups}"
validation_database="bincang_restore_validation_$$"
backup_file="$backup_directory/bincang-$(date -u +%Y%m%dT%H%M%SZ).dump"

mkdir -p "$backup_directory"
umask 077

cleanup() {
  docker compose exec -T postgres dropdb --if-exists -U "$database_user" "$validation_database" >/dev/null
}
trap cleanup EXIT

docker compose exec -T postgres pg_dump \
  -U "$database_user" \
  -d "$database_name" \
  --format=custom \
  --no-owner \
  --no-acl > "$backup_file"

docker compose exec -T postgres createdb -U "$database_user" "$validation_database"
docker compose exec -T postgres pg_restore \
  -U "$database_user" \
  -d "$validation_database" \
  --no-owner \
  --no-acl < "$backup_file"

table_count="$(docker compose exec -T postgres psql -U "$database_user" -d "$validation_database" -Atc "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public'")"
migration_count="$(docker compose exec -T postgres psql -U "$database_user" -d "$validation_database" -Atc "SELECT COUNT(*) FROM schema_migrations")"

if [[ "$table_count" -lt 12 || "$migration_count" -lt 4 ]]; then
  echo "Restore validation failed: tables=$table_count migrations=$migration_count" >&2
  exit 1
fi

echo "Backup and restore verified: $backup_file (tables=$table_count migrations=$migration_count)"
