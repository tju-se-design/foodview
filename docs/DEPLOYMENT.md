# 食见（FoodView）从零部署与复现手册

| 文档属性 | 内容 |
| --- | --- |
| **文档编号** | `FV-OPS-001` |
| **版本号** | `v0.1`（随 `v0.3` 生产实测后定稿） |
| **依据基线** | [SDS §5 部署架构与运行视图](Software-Design-Specification.md#5-部署架构与运行视图) · [CONVENTION.md](../CONVENTION.md) |

---

## 1. 部署拓扑概览

生产环境采用单机 Docker Compose 三容器隔离部署（详见 [部署架构图](assets/sds/deployment-architecture.png)）：

- **`foodview-nginx`**：唯一对外暴露端口的容器，托管 H5 生产构建产物（已构建期剔除开发测试登录），反向代理 `/api/**` 至内网 `foodview-backend:8080`，仅放行 `/api/actuator/health` 并屏蔽其他 Actuator 端点（返回 `404`）。
- **`foodview-backend`**：基于 `eclipse-temurin:25-jre` 运行非 root 进程，仅驻留内网 `foodview-net`；启动时自动执行 Flyway 迁移，按环境变量引导创建初始平台运营账号（幂等）。
- **`foodview-mysql-prod`**：MySQL 8.4（`utf8mb4_0900_ai_ci`、`Asia/Shanghai`），仅驻留内网不暴露宿主机 `3306` 端口，数据持久化于命名卷 `foodview-mysql-prod-data`。

---

## 2. 本地开发与空库重放（从零启动）

### 前置依赖
- JDK 25、Node 26 + pnpm `12.18.0`、Docker Desktop（确保 `docker info` 正常）。

### 启动步骤

```bash
# 1. 启动全新空库（如需清空历史数据重放 Flyway，先执行 docker compose down -v）
docker compose up -d

# 2. 启动后端（默认激活 dev profile，监听 8080，自动执行当前已合入的 Flyway 迁移脚本）
cd backend && ./mvnw spring-boot:run

# 3. 启动前端 H5 开发服务（监听 5173，/api 自动代理到 8080）
cd frontend && pnpm install --frozen-lockfile && pnpm dev:h5
```

### 冒烟验证

```bash
curl -s http://localhost:8080/api/actuator/health
curl -s http://localhost:8080/api/ping
```

微信小程序端执行 `cd frontend && pnpm dev:mp-weixin`，用微信开发者工具打开 `frontend/dist/dev/mp-weixin`。

---

## 3. 生产单机容器化部署（Linux 云服务器）

### 3.1 准备环境变量（严禁入库）

```bash
git clone https://github.com/tju-se-design/foodview.git
cd foodview
cp .env.prod.example .env.prod
chmod 600 .env.prod
```

编辑 `.env.prod`，生成并填写高强度随机密钥（可用 `openssl rand -base64 48` 生成 `JWT_SECRET`）：
- `MYSQL_ROOT_PASSWORD`、`DB_PASSWORD`
- `JWT_SECRET`（长度须 `>= 32` 字节，未配置时后端拒绝启动）
- `WECHAT_APP_ID`、`WECHAT_APP_SECRET`
- `BOOTSTRAP_OPERATOR_USERNAME`、`BOOTSTRAP_OPERATOR_PASSWORD`（首次部署自动创建初始运营账号，首登后修改密码）

### 3.2 构建并启动服务

```bash
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build
docker compose --env-file .env.prod -f docker-compose.prod.yml ps
```

### 3.3 生产验收检查清单

```bash
# 1. 健康探针应返回 {"status":"UP"}
curl -fsS http://127.0.0.1/api/actuator/health

# 2. 未暴露的 Actuator 端点应返回 404
curl -i http://127.0.0.1/api/actuator/env

# 3. 生产环境开发测试登录端点应返回 404（UC-601 2c / TC-AUTH-06）
curl -i -X POST http://127.0.0.1/api/auth/dev-login \
  -H "Content-Type: application/json" \
  -d '{"mockAccountKey":"student_demo"}'

# 4. 确认 8080 与 3306 未暴露到宿主机公网
ss -tlnp | grep -E ':(80|443|8080|3306)\b'
```

---

## 4. HTTPS 与微信小程序真机配置

1. 为已备案域名申请 TLS 证书（如 Let's Encrypt / 云厂商免费证书）。若宿主机前置 Nginx / Caddy 负责 `443 ssl` 终止与 `80 -> 443` 301 重定向，可在 `.env.prod` 中将 `HTTP_PORT` 改为 `127.0.0.1:8088`（或宿主机内网端口）并由宿主机反代转发至该端口；也可扩展 `frontend/nginx.conf` 直接挂载证书监听 `443 ssl`。
2. 在微信公众平台 → 开发管理 → 服务器域名中，将 `https://<your-domain>` 加入 `request` 合法域名。
3. 构建小程序生产包并核对主包体积 `<= 2MB`：

```bash
cd frontend
VITE_API_BASE=https://<your-domain>/api pnpm build:mp-weixin
```

---

## 5. 数据库每日冷备与恢复演练

### 5.1 每日冷备（严格校验管道失败，防止空备份误删历史）

在宿主机保存独立脚本 `/usr/local/bin/foodview-backup.sh`（替换 `/path/to/foodview` 为实际部署目录）并配置 `cron`（每日凌晨 03:30 执行，保留近 14 天）：

```bash
#!/usr/bin/env bash
set -euo pipefail

ENV_FILE="/path/to/foodview/.env.prod"
BACKUP_DIR="/var/backups/foodview"
mkdir -p "$BACKUP_DIR"

# 从 .env.prod 读取 DB_NAME 与 MYSQL_ROOT_PASSWORD（兼容自定义库名）
set -a
source "$ENV_FILE"
set +a
DB_NAME="${DB_NAME:-foodview}"

STAMP="$(date +%F_%H%M%S)"
TMP_FILE="$BACKUP_DIR/${DB_NAME}_${STAMP}.sql.gz.tmp"
OUT_FILE="$BACKUP_DIR/${DB_NAME}_${STAMP}.sql.gz"
trap 'rm -f "$TMP_FILE"' EXIT

# 校验管道每一步并做压缩完整性自检，成功后才原子发布并清理 14 天前旧档
docker exec foodview-mysql-prod sh -c 'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --databases "$1"' -- "$DB_NAME" \
  | gzip -c > "$TMP_FILE"
gzip -t "$TMP_FILE"
test -s "$TMP_FILE"
mv "$TMP_FILE" "$OUT_FILE"

find "$BACKUP_DIR" -name "${DB_NAME}_*.sql.gz" -mtime +14 -delete
```

### 5.2 隔离恢复演练（严禁在生产容器执行）

演练必须启动**独立临时 MySQL 8.4 容器与匿名卷**，全程启用 `set -euo pipefail`，按本次创建的容器 ID 操作和清理，设置就绪超时与硬校验门禁（绝不连接生产容器 `foodview-mysql-prod` 或挂载生产数据卷）：

```bash
#!/usr/bin/env bash
set -euo pipefail

DB_NAME="${DB_NAME:-foodview}"
BACKUP_FILE="${BACKUP_FILE:-/var/backups/foodview/${DB_NAME}_YYYY-MM-DD_033000.sql.gz}"
EXPECTED_FLYWAY_VERSION="${EXPECTED_FLYWAY_VERSION:-2}"
EXPECTED_MIN_ACCOUNTS="${EXPECTED_MIN_ACCOUNTS:-1}"
WAIT_TIMEOUT_SEC="${WAIT_TIMEOUT_SEC:-60}"
DRILL_PASS="drill_temp_pass_only"
DRILL_CID=""

cleanup() {
  if [[ -n "$DRILL_CID" ]]; then
    docker rm -fv "$DRILL_CID" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

# 1. 先核验备份文件存在且压缩完整，损坏备份立即中止
test -s "$BACKUP_FILE"
gzip -t "$BACKUP_FILE"

# 2. 启动独立临时容器与匿名卷（不使用固定容器名，避免撞名误操作；始终按 DRILL_CID 管控）
DRILL_CID="$(docker run -d \
  -e MYSQL_ROOT_PASSWORD="$DRILL_PASS" \
  -e TZ=Asia/Shanghai \
  mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci)"

# 3. 带超时与容器存活检测的就绪等待（启动异常或超时立即报错退出）
DEADLINE=$((SECONDS + WAIT_TIMEOUT_SEC))
READY=0
while (( SECONDS < DEADLINE )); do
  STATUS="$(docker inspect -f '{{.State.Status}}' "$DRILL_CID" 2>/dev/null || echo 'missing')"
  if [[ "$STATUS" != "running" ]]; then
    echo "ERROR: drill container exited unexpectedly (status=$STATUS)" >&2
    exit 1
  fi
  if docker exec "$DRILL_CID" mysqladmin ping -h 127.0.0.1 -uroot -p"$DRILL_PASS" --silent >/dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 2
done
if (( READY != 1 )); then
  echo "ERROR: drill container did not become ready within ${WAIT_TIMEOUT_SEC}s" >&2
  exit 1
fi

# 4. 导入备份（pipefail 保证 gunzip 或 mysql 任一失败立即中止）
gunzip -c "$BACKUP_FILE" \
  | docker exec -i "$DRILL_CID" sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'

# 5. 硬校验门禁：核对 Flyway 失败数为 0、目标迁移版本成功、关键表记录数达标
FAILED_MIGRATIONS="$(docker exec "$DRILL_CID" sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success <> 1;"' -- "$DB_NAME")"
APPLIED_VERSIONS="$(docker exec "$DRILL_CID" sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT version FROM flyway_schema_history WHERE success = 1;"' -- "$DB_NAME")"
ACCOUNT_COUNT="$(docker exec "$DRILL_CID" sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT COUNT(*) FROM account;"' -- "$DB_NAME")"

if [[ "$FAILED_MIGRATIONS" != "0" ]]; then
  echo "ERROR: found $FAILED_MIGRATIONS failed Flyway migrations" >&2
  exit 1
fi
if ! printf '%s\n' "$APPLIED_VERSIONS" | grep -Fxq "$EXPECTED_FLYWAY_VERSION"; then
  echo "ERROR: expected Flyway version ${EXPECTED_FLYWAY_VERSION} not found with success=1" >&2
  exit 1
fi
if (( ACCOUNT_COUNT < EXPECTED_MIN_ACCOUNTS )); then
  echo "ERROR: account_count=${ACCOUNT_COUNT} is below expected minimum ${EXPECTED_MIN_ACCOUNTS}" >&2
  exit 1
fi

echo "DRILL_RESTORE_VERIFIED: db=${DB_NAME} flyway_v=${EXPECTED_FLYWAY_VERSION} failed=0 accounts=${ACCOUNT_COUNT}"
# trap EXIT 会自动销毁 DRILL_CID 及其匿名卷
```

### 5.3 生产灾难恢复（仅限故障停写窗口，校验与人工确认双门禁）

全程启用 `set -euo pipefail`；任一环节失败（备份损坏、应急快照失败、导入失败、迁移/行数校验不符或未通过人工二次确认）立即中止，**绝不触发 `backend` 重启**：

```bash
#!/usr/bin/env bash
set -euo pipefail

ENV_FILE="${ENV_FILE:-.env.prod}"
COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.prod.yml}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/foodview}"
EXPECTED_FLYWAY_VERSION="${EXPECTED_FLYWAY_VERSION:-2}"
EXPECTED_MIN_ACCOUNTS="${EXPECTED_MIN_ACCOUNTS:-1}"

set -a
source "$ENV_FILE"
set +a
DB_NAME="${DB_NAME:-foodview}"
BACKUP_FILE="${BACKUP_FILE:-$BACKUP_DIR/${DB_NAME}_YYYY-MM-DD_033000.sql.gz}"

# 1. 停写前先校验目标备份文件存在且压缩完整，避免误停业务
test -s "$BACKUP_FILE"
gzip -t "$BACKUP_FILE"

# 2. 停止后端写入，防止恢复过程中产生脏写
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" stop backend

# 3. 强制留存并校验当前生产库的应急快照（快照不可用时中止恢复，不覆盖生产数据）
mkdir -p "$BACKUP_DIR"
STAMP="$(date +%F_%H%M%S)"
EMERGENCY_TMP="$BACKUP_DIR/${DB_NAME}_pre_restore_${STAMP}.sql.gz.tmp"
EMERGENCY_FILE="$BACKUP_DIR/${DB_NAME}_pre_restore_${STAMP}.sql.gz"
trap 'rm -f "$EMERGENCY_TMP"' EXIT

docker exec foodview-mysql-prod sh -c 'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --databases "$1"' -- "$DB_NAME" \
  | gzip -c > "$EMERGENCY_TMP"
gzip -t "$EMERGENCY_TMP"
test -s "$EMERGENCY_TMP"
mv "$EMERGENCY_TMP" "$EMERGENCY_FILE"

# 4. 导入目标备份（pipefail 确保任一环节失败立即退出，不执行重启）
gunzip -c "$BACKUP_FILE" \
  | docker exec -i foodview-mysql-prod sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'

# 5. 导入后硬校验门禁：不通过则保持 backend 停写并退出
FAILED_MIGRATIONS="$(docker exec foodview-mysql-prod sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success <> 1;"' -- "$DB_NAME")"
APPLIED_VERSIONS="$(docker exec foodview-mysql-prod sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT version FROM flyway_schema_history WHERE success = 1;"' -- "$DB_NAME")"
ACCOUNT_COUNT="$(docker exec foodview-mysql-prod sh -c 'exec mysql -N -B -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT COUNT(*) FROM account;"' -- "$DB_NAME")"

if [[ "$FAILED_MIGRATIONS" != "0" ]]; then
  echo "ERROR: restore verification failed (failed_migrations=$FAILED_MIGRATIONS); backend remains stopped" >&2
  exit 1
fi
if ! printf '%s\n' "$APPLIED_VERSIONS" | grep -Fxq "$EXPECTED_FLYWAY_VERSION"; then
  echo "ERROR: restore verification failed (missing Flyway version ${EXPECTED_FLYWAY_VERSION}); backend remains stopped" >&2
  exit 1
fi
if (( ACCOUNT_COUNT < EXPECTED_MIN_ACCOUNTS )); then
  echo "ERROR: restore verification failed (account_count=${ACCOUNT_COUNT} < ${EXPECTED_MIN_ACCOUNTS}); backend remains stopped" >&2
  exit 1
fi

# 6. 人工二次确认后才恢复后端写入并核对健康探针
echo "恢复校验通过：emergency_snapshot=${EMERGENCY_FILE} flyway_v=${EXPECTED_FLYWAY_VERSION} failed=0 accounts=${ACCOUNT_COUNT}"
read -r -p "确认重启 backend 恢复写入？输入 YES 继续: " CONFIRM
if [[ "$CONFIRM" != "YES" ]]; then
  echo "已取消重启，backend 保持停写状态。" >&2
  exit 1
fi

docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" start backend
curl -fsS http://127.0.0.1/api/actuator/health
```

---

## 6. 常见问题排查

- **后端启动报 `foodview.jwt.secret must be configured with at least 32 UTF-8 bytes`**：检查 `.env.prod` 中 `JWT_SECRET` 长度并重新执行 `up -d`。
- **Flyway 迁移校验失败**：确认未手动修改已提交迁移脚本；本地测试环境可执行 `docker compose down -v && docker compose up -d` 清空卷后重放。
- **微信登录提示“登录暂不可用”**：核对 `WECHAT_APP_ID` / `WECHAT_APP_SECRET` 与服务器出网 `api.weixin.qq.com:443` 连通性；失败时前端应保持访客只读态。
