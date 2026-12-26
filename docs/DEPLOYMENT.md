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

演练必须启动**独立临时 MySQL 8.4 容器与匿名卷**，绝不连接生产容器 `foodview-mysql-prod` 或挂载生产数据卷：

```bash
# 1. 指定待验备份包与独立临时容器（仅用于演练，不接生产网络）
DB_NAME="foodview"
BACKUP_FILE="/var/backups/foodview/${DB_NAME}_YYYY-MM-DD_033000.sql.gz"
DRILL_PASS="drill_temp_pass_only"

gzip -t "$BACKUP_FILE"
docker run -d --rm --name foodview-mysql-restore-drill \
  -e MYSQL_ROOT_PASSWORD="$DRILL_PASS" \
  -e TZ=Asia/Shanghai \
  mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci

# 2. 等待临时容器就绪后导入备份（绝不写入 foodview-mysql-prod）
until docker exec foodview-mysql-restore-drill mysqladmin ping -h 127.0.0.1 -uroot -p"$DRILL_PASS" --silent; do sleep 2; done
gunzip -c "$BACKUP_FILE" | docker exec -i foodview-mysql-restore-drill sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'

# 3. 核对迁移版本与关键表行数，并确认生产容器未受影响
docker exec foodview-mysql-restore-drill sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SHOW TABLES; SELECT version, description, success FROM flyway_schema_history; SELECT COUNT(*) AS account_count FROM account;"' -- "$DB_NAME"

# 4. 演练结束立即销毁临时容器与匿名卷
docker rm -fv foodview-mysql-restore-drill
```

### 5.3 生产灾难恢复（仅限故障停写窗口，人工二次确认后执行）

```bash
# 1. 停止后端写入，防止恢复过程中产生脏写；先对当前生产库留存应急快照
docker compose --env-file .env.prod -f docker-compose.prod.yml stop backend
set -a && source .env.prod && set +a
DB_NAME="${DB_NAME:-foodview}"
BACKUP_FILE="/var/backups/foodview/${DB_NAME}_YYYY-MM-DD_033000.sql.gz"

# 2. 校验备份完整性并导入生产库
gzip -t "$BACKUP_FILE"
gunzip -c "$BACKUP_FILE" | docker exec -i foodview-mysql-prod sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'

# 3. 核对迁移历史与关键表后重启后端并验证健康探针
docker exec foodview-mysql-prod sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$1" -e "SELECT version, description, success FROM flyway_schema_history; SELECT COUNT(*) AS account_count FROM account;"' -- "$DB_NAME"
docker compose --env-file .env.prod -f docker-compose.prod.yml start backend
curl -fsS http://127.0.0.1/api/actuator/health
```

---

## 6. 常见问题排查

- **后端启动报 `foodview.jwt.secret must be configured with at least 32 UTF-8 bytes`**：检查 `.env.prod` 中 `JWT_SECRET` 长度并重新执行 `up -d`。
- **Flyway 迁移校验失败**：确认未手动修改已提交迁移脚本；本地测试环境可执行 `docker compose down -v && docker compose up -d` 清空卷后重放。
- **微信登录提示“登录暂不可用”**：核对 `WECHAT_APP_ID` / `WECHAT_APP_SECRET` 与服务器出网 `api.weixin.qq.com:443` 连通性；失败时前端应保持访客只读态。
