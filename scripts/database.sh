#!/usr/bin/env bash
# Run from the repository root. Never source an environment file as shell code.
set -euo pipefail
umask 077
export LC_ALL=C
mode=${1:-}
bundle=${2:-}
backup_root=${BACKUP_DIR:-/var/backups/foodview}
timeout=${WAIT_TIMEOUT_SEC:-120}
version=${EXPECTED_FLYWAY_VERSION:-2}
minimum=${EXPECTED_MIN_ACCOUNTS:-1}
drill_id=
scratch=$(mktemp -d)
cleanup() {
  if [[ -n $drill_id ]]; then docker rm -fv "$drill_id" >/dev/null || true; fi
  rm -rf -- "$scratch"
}
trap cleanup EXIT
fail() { echo "ERROR: $*" >&2; exit 1; }
compose() {
  docker compose --env-file "${ENV_FILE:-.env.prod}" -f "${COMPOSE_FILE:-docker-compose.prod.yml}" "$@"
}
[[ $timeout =~ ^[1-9][0-9]*$ && $minimum =~ ^[1-9][0-9]*$ && $version =~ ^[1-9][0-9]*(\.[0-9]+)*$ ]] ||
  fail "Invalid timeout, account minimum or migration version"
case "$mode" in
  drill) db=${DB_NAME:?Set DB_NAME explicitly for an isolated drill} ;;
  backup|restore)
    live=$(compose ps -q mysql)
    [[ $live =~ ^[a-f0-9]{12,64}$ ]] || fail "Expected one running MySQL container"
    db=$(docker exec "$live" printenv MYSQL_DATABASE)
    [[ ${DB_NAME:-$db} == "$db" ]] || fail "DB_NAME disagrees with running MySQL"
    ;;
  *) fail "Usage: bash scripts/database.sh backup | drill DIRECTORY | restore DIRECTORY" ;;
esac
[[ $db =~ ^[a-zA-Z][a-zA-Z0-9_]{0,63}$ ]] || fail "Invalid application database name"
case "${db,,}" in mysql|sys|information_schema|performance_schema) fail "Reserved database";; esac

query() {
  docker exec "$1" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B "$1" -e "$2"' -- "$db" "$2"
}
dump() {
  # A single schema without --databases. Only the importer selects the target.
  docker exec "$1" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot \
    --single-transaction --no-tablespaces --skip-comments --skip-extended-insert \
    --order-by-primary --hex-blob --set-gtid-purged=OFF --routines "$1"' -- "$db"
}
inventory() {
  # One INSERT per record. Include empty tables and sort rows independently of scan order.
  awk '/^CREATE TABLE / {print $3} /^INSERT INTO / {n[$3]++}
       END {for (t in n) print t, n[t]}' "$1" | sort
  awk '/^INSERT INTO /' "$1" | sort | sha256sum
}
schema_version() {
  query "$1" 'SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1'
}
check_schema() {
  local current accounts
  current=$(schema_version "$1")
  [[ $current == "$version" ]] || fail "Unexpected latest Flyway version"
  [[ $(query "$1" 'SELECT COUNT(*) FROM flyway_schema_history WHERE success <> 1') == 0 ]] ||
    fail "Failed migration"
  accounts=$(query "$1" 'SELECT COUNT(*) FROM account')
  [[ $accounts =~ ^[0-9]+$ ]] && (( accounts >= minimum )) || fail "Account count below minimum"
  query "$1" 'SELECT COUNT(*) FROM user_session; SELECT COUNT(*) FROM notification;' >/dev/null
}
check_restore_target() {
  [[ $(compose ps -q mysql) == "$live" ]] || fail "Target container changed"
  check_schema "$live"
  # inventory writes one bare, backtick-quoted table name per CREATE TABLE.
  awk '/^`[[:alnum:]_]+`$/ {print}' "$bundle/records" | sort > "$scratch/expected-tables"
  query "$live" "SELECT CONCAT(CHAR(96), TABLE_NAME, CHAR(96)) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'" | sort > "$scratch/live-tables"
  cmp -s "$scratch/expected-tables" "$scratch/live-tables" || fail "Target table set differs from backup"
}
snapshot() {
  local dir actual
  check_schema "$live"
  actual=$(schema_version "$live")
  [[ $actual == "$version" ]] || fail "Migration version changed before snapshot"
  mkdir -p "$backup_root"
  dir=$(mktemp -d "$backup_root/${db}_$1_$(date -u +%Y%m%dT%H%M%SZ)_XXXXXXXX")
  dump "$live" > "$scratch/export.sql"
  test -s "$scratch/export.sql"
  [[ $(schema_version "$live") == "$actual" ]] || fail "Migration version changed during snapshot"
  gzip -c "$scratch/export.sql" > "$dir/data.sql.gz"
  gzip -t "$dir/data.sql.gz"
  inventory "$scratch/export.sql" > "$dir/records"
  printf '%s\n' "$db" > "$dir/database"
  printf '%s\n' "$actual" > "$dir/version"
  (cd "$dir" && sha256sum database version records data.sql.gz > SHA256SUMS.tmp && mv SHA256SUMS.tmp SHA256SUMS)
  printf 'Snapshot saved to %s\n' "$dir"
  if [[ $1 == emergency ]]; then
    # The emergency copy must itself be restorable before the first live write.
    DB_NAME="$db" EXPECTED_FLYWAY_VERSION="$actual" bash "$0" drill "$dir"
  fi
}
verify_files() {
  [[ -d $bundle && -s $bundle/SHA256SUMS ]] || fail "Missing or incomplete backup directory"
  (cd "$bundle" && sha256sum database version records data.sql.gz | cmp - SHA256SUMS)
  [[ $(<"$bundle/database") == "$db" ]] || fail "Backup database does not match target"
  [[ $(<"$bundle/version") == "$version" ]] || fail "Backup migration version mismatch"
  gzip -dc "$bundle/data.sql.gz" > "$scratch/import.sql"
  test -s "$scratch/import.sql"
  if grep -Eiq '^[[:space:]]*(USE[[:space:]]|(CREATE|ALTER|DROP)[[:space:]]+(DATABASE|SCHEMA)[[:space:]])' "$scratch/import.sql"; then
    fail "Database selection in dump is not supported"
  fi
  inventory "$scratch/import.sql" | cmp - "$bundle/records"
}
import_checked() {
  local cid=$1
  docker exec -i "$cid" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$1"' -- "$db" < "$scratch/import.sql"
  check_schema "$cid"
  dump "$cid" > "$scratch/replayed.sql"
  inventory "$scratch/replayed.sql" | cmp - "$bundle/records"
}
drill() {
  local deadline
  drill_id=$(docker run --rm -d --network none \
    -e MYSQL_ROOT_PASSWORD="$(openssl rand -hex 24)" -e MYSQL_DATABASE="$db" -e TZ=Asia/Shanghai mysql:8.4)
  [[ $drill_id =~ ^[a-f0-9]{64}$ ]] || fail "Missing container ID"
  deadline=$((SECONDS + timeout))
  until docker exec "$drill_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -uroot "$MYSQL_DATABASE" -e "SELECT 1"' >/dev/null 2>&1; do
    [[ $(docker inspect -f '{{.State.Running}}' "$drill_id") == true ]] || fail "Drill container stopped"
    (( SECONDS < deadline )) || fail "Drill readiness timeout"
    sleep 2
  done
  import_checked "$drill_id"
  echo "Verified isolated restore of $db at V$version"
}
if [[ $mode == backup ]]; then
  snapshot daily
  exit 0
fi

verify_files
if [[ $mode == restore ]]; then check_restore_target; fi
drill
[[ $mode == restore ]] || exit 0
read -r -p "Stop backend and replace $db from $bundle? Type the database name: " confirm
[[ $confirm == "$db" ]] || fail "Cancelled"
check_restore_target
compose stop backend
# Any failure from here until the final confirmation leaves the backend stopped.
check_restore_target
snapshot emergency
check_restore_target
import_checked "$live"
read -r -p "Database verified. Type YES to restart backend: " confirm
[[ $confirm == YES ]] || fail "Cancelled. Backend remains stopped"
compose start backend
backend=$(compose ps -q backend)
deadline=$((SECONDS + timeout))
until [[ $(docker inspect -f '{{.State.Health.Status}}' "$backend") == healthy ]]; do
  (( SECONDS < deadline )) || fail "Backend health timeout. Inspect the service before allowing traffic"
  sleep 2
done
echo "Backend healthy"
