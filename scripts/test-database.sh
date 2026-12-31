#!/usr/bin/env bash
# Run only against freshly created, project-scoped resources. No operator .env or backup input.
set -euo pipefail
umask 077
export LC_ALL=C MSYS_NO_PATHCONV=1
root=$(cd "$(dirname "$0")/.." && pwd)
: "${TEST_BACKEND_IMAGE:?Specify the local backend test image}"
: "${TEST_NGINX_IMAGE:?Specify the local nginx test image}"
version=${1:-2}
[[ $version =~ ^[1-9][0-9]*(\.[0-9]+)*$ ]] || exit 2
other_version="$version.1"
project=fvcheck$(openssl rand -hex 8)
export COMPOSE_PROJECT_NAME=$project COMPOSE_FILE=stack.yml ENV_FILE=runtime.env
export DB_NAME=$project DB_USERNAME=fvcheck BACKUP_DIR=snapshots EXPECTED_FLYWAY_VERSION=$version
export EXPECTED_MIN_ACCOUNTS=1 WAIT_TIMEOUT_SEC=150
export MYSQL_ROOT_PASSWORD=$(openssl rand -hex 24)
export DB_PASSWORD=$(openssl rand -hex 24)
export JWT_SECRET=$(openssl rand -hex 32)
export BOOTSTRAP_OPERATOR_USERNAME=fixture_op BOOTSTRAP_OPERATOR_PASSWORD=$(openssl rand -hex 16)
unset WECHAT_APP_ID WECHAT_APP_SECRET COMPOSE_ENV_FILES COMPOSE_PROFILES
work=$(mktemp -d)
[[ $work == /*/tmp.* ]] || exit 1
cd "$work"
compose() { docker compose --env-file "$ENV_FILE" -f stack.yml "$@"; }
fail() { echo "FAIL: $*" >&2; exit 1; }
cleanup() {
  cd "$work"
  [[ $work == /*/tmp.* && $PWD == "$work" ]] || exit 1
  if [[ $started_stack == yes ]]; then
    compose down --volumes || { echo "Cleanup failed: $project" >&2; exit 1; }
  fi
  find . -mindepth 1 -delete
  cd "$root"
  rmdir "$work"
}
started_stack=no
trap cleanup EXIT
# Keep all generated config and synthetic dumps inside this directory.
touch "$ENV_FILE"
cp "$root/scripts/database.sh" .
# Keep the prod dependency graph and health checks, remove fixed container/network/volume names.
sed -e '/^    container_name:/d' -e '/^    name:/d' \
    -e 's/restart: unless-stopped/restart: "no"/' \
    -e 's/".*:80"/"127.0.0.1::80"/' \
    -e '/^    build:$/,+2d' \
    -e '/^  backend:$/a\    image: ${TEST_BACKEND_IMAGE}' \
    -e '/^  nginx:$/a\    image: ${TEST_NGINX_IMAGE}' \
    "$root/docker-compose.prod.yml" > stack.yml
compose config -q
# Refuse to start if the template introduces a fixed/external resource or a new mount.
if grep -Eq '^[[:space:]]+(name|container_name|external):' stack.yml; then fail "shared resource"; fi
[[ $(grep -c '^[[:space:]]*- .*:/' stack.yml) == 1 ]] || fail "unexpected mount"
grep -Fxq '      - foodview-mysql-prod-data:/var/lib/mysql' stack.yml || fail "missing private volume"
grep -Fxq '      - "127.0.0.1::80"' stack.yml || fail "port exposure"
[[ $(compose config --volumes) == foodview-mysql-prod-data ]] || fail "unexpected volumes"
[[ -z $(docker ps -aq --filter "label=com.docker.compose.project=$project") ]] || fail "project collision"
! docker volume inspect "${project}_foodview-mysql-prod-data" >/dev/null 2>&1 || fail "volume collision"
started_stack=yes
compose up -d --wait --wait-timeout 210 --pull never --no-build
mysql=$(compose ps -q mysql)
backend=$(compose ps -q backend)
for id in "$mysql" "$backend"; do
  [[ $(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$id") == "$project" ]] || fail "foreign container"
  [[ -z $(docker port "$id") ]] || fail "published private port"
done
api=http://$(compose port nginx 80)/api
http() {
  local status
  status=$(curl --noproxy '*' --max-time 10 -sS -o result -w '%{http_code}' -X "$1" "$api/$2")
  [[ $status == "$3" ]] || fail "$2: HTTP $status"
}
health() {
  http GET actuator/health 200
  grep -Eq '"status" *: *"UP"' result || fail "health"
}
sql() {
  docker exec "$mysql" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -NB "$MYSQL_DATABASE" -e "$1"' -- "$1"
}
[[ $(sql 'SELECT DATABASE()') == "$project" ]] || fail "foreign database"
health
for endpoint in actuator actuator/ actuator/env actuator/beans; do http GET "$endpoint" 404; done
http POST auth/dev-login 404
echo "PASS production exposure"
sql "UPDATE account SET nickname='baseline' WHERE username='fixture_op'"
# Use references from this isolated database, independent of future seed IDs.
dish_id=
if (( ${version%%.*} >= 3 )); then
  dish_id=$(sql "
    INSERT INTO canteen(name) VALUES ('fixture_canteen');
    SET @canteen=LAST_INSERT_ID();
    INSERT INTO stall(canteen_id,name) VALUES (@canteen,'fixture_stall');
    SET @stall=LAST_INSERT_ID();
    INSERT INTO account(account_type,role,username,nickname,bound_canteen_id,bound_stall_id)
        VALUES ('INTERNAL','STALL_STAFF','fixture_staff','staff',@canteen,@stall);
    INSERT INTO dish_archive(dish_name,category) VALUES ('fixture_dish','fixture');
    INSERT INTO stall_dish(stall_id,dish_archive_id,price_cents) VALUES (@stall,LAST_INSERT_ID(),750);
    SELECT LAST_INSERT_ID()")
  [[ $dish_id =~ ^[1-9][0-9]*$ ]] || fail "missing fixture dish"
fi
verify_catalog() {
  local price=$1
  [[ -n $dish_id ]] || return 0
  [[ $(sql "SELECT COUNT(*) FROM stall_dish sd
    JOIN dish_archive d ON d.id=sd.dish_archive_id
    JOIN stall s ON s.id=sd.stall_id
    JOIN canteen c ON c.id=s.canteen_id
    JOIN account a ON a.bound_stall_id=s.id AND a.bound_canteen_id=c.id
    WHERE sd.id=$dish_id AND sd.price_cents=$price AND d.dish_name='fixture_dish'
      AND s.name='fixture_stall' AND c.name='fixture_canteen' AND a.username='fixture_staff'") == 1 ]] ||
    fail "catalog or staff binding mismatch"
  http GET "stall-dishes/$dish_id" 200
  grep -Eq '"priceCents"[[:space:]]*:[[:space:]]*'"$price"'[,}]' result || fail "public price mismatch"
}
verify_catalog 750
bash database.sh backup
bundles=(snapshots/*_daily_*)
bundle=${bundles[0]}
[[ -s $bundle/SHA256SUMS ]] || fail "incomplete snapshot"
sql "UPDATE account SET nickname='later' WHERE username='fixture_op'"
if [[ -n $dish_id ]]; then
  sql "UPDATE stall_dish SET price_cents=990 WHERE id=$dish_id"
fi
verify_catalog 990
started=$(docker inspect -f '{{.State.StartedAt}}' "$backend")
reject() {
  local expected=$1
  shift
  if printf '%s\nYES\n' "$project" | env "$@" bash database.sh restore "$bundle" >rejection 2>&1; then
    fail "unexpected success ($expected)"
  fi
  grep -Fq "$expected" rejection || fail "wrong rejection ($expected)"
  [[ $(docker inspect -f '{{.State.StartedAt}}' "$backend") == "$started" ]] || fail "backend restarted"
  [[ $(sql "SELECT nickname FROM account WHERE username='fixture_op'") == later ]] || fail "live data changed"
  health
  verify_catalog 990
  echo "PASS $expected"
}
reject 'DB_NAME disagrees' DB_NAME=another_fixture
# A valid manifest for a different schema must fail the identity check.
cp "$bundle/database" original-name
cp "$bundle/SHA256SUMS" original-manifest
printf 'other_fixture\n' > "$bundle/database"
(cd "$bundle" && sha256sum database version records data.sql.gz > SHA256SUMS)
reject 'Backup database does not match target'
mv original-name "$bundle/database"
mv original-manifest "$bundle/SHA256SUMS"
reject 'Backup migration version mismatch' EXPECTED_FLYWAY_VERSION="$other_version"
reject 'Account count below minimum' EXPECTED_MIN_ACCOUNTS=99999
sql "UPDATE flyway_schema_history SET success=0 WHERE version='$version'"
reject 'Failed migration'
sql "UPDATE flyway_schema_history SET success=1,version='$other_version' WHERE version='$version'"
reject 'Unexpected latest Flyway version'
sql "UPDATE flyway_schema_history SET version='$version' WHERE version='$other_version'"
sql 'CREATE TABLE fixture_extra (id INT PRIMARY KEY)'
reject 'Target table set differs'
sql 'DROP TABLE fixture_extra'
cp "$bundle/data.sql.gz" intact
printf 'damage' >> "$bundle/data.sql.gz"
reject 'SHA256SUMS differ'
mv intact "$bundle/data.sql.gz"
reject 'Drill readiness timeout' WAIT_TIMEOUT_SEC=1
printf '%s\nYES\n' "$project" | bash database.sh restore "$bundle"
[[ $(sql "SELECT nickname FROM account WHERE username='fixture_op'") == baseline ]] || fail "restore"
emergency=(snapshots/*_emergency_*)
[[ -s ${emergency[0]}/SHA256SUMS ]] || fail "missing emergency snapshot"
health
verify_catalog 750
if [[ -n $dish_id ]]; then echo "PASS restored catalog, public price and staff binding"; fi
echo "PASS restored baseline, emergency snapshot and healthy proxy"
