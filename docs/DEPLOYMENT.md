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

每条命令都从仓库根目录执行，后端和前端分别使用独立终端。

```bash
# 1. 启动本地开发库。空库迁移验收使用独立测试容器，保留现有数据卷
docker compose up -d

# 2. 启动后端（默认激活 dev profile，监听 8080，自动执行当前已合入的 Flyway 迁移脚本）
cd backend && ./mvnw spring-boot:run

# 3. 启动前端 H5 开发服务（监听 5173，/api 自动代理到 8080）
cd frontend && pnpm install --frozen-lockfile && pnpm dev:h5
```

### 独立空库重放

在 Docker 运行时，从仓库根目录执行 `(cd backend && ./mvnw -B -DskipUTs=true verify)`。集成测试使用 Testcontainers 创建临时 MySQL 8.4 并运行 Flyway。核对 Failsafe 汇总无失败、错误或跳过，迁移达到目标版本。该步骤无需先启动开发库。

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
- `BOOTSTRAP_OPERATOR_USERNAME`、`BOOTSTRAP_OPERATOR_PASSWORD`（首次部署引导创建运营账号，首次登录后必须改密。密码须为 8～64 个 UTF-16 代码单元，且 UTF-8 编码不超过 72 字节。超限时跳过创建并输出不含凭据的告警）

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
for suffix in "" / /env /beans; do
  test "$(curl -sS -o /dev/null -w '%{http_code}' "http://127.0.0.1/api/actuator$suffix")" = 404 || exit 1
done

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

## 5. 数据库备份与恢复

下列命令以 V3 为例，执行前根据目标发布包的最高迁移号显式设置 `EXPECTED_FLYWAY_VERSION`。备份来源与恢复目标必须同版本，脚本省略参数时仍默认 V2。

在仓库根目录使用 [scripts/database.sh](../scripts/database.sh)。脚本需要 Bash、Docker Compose、OpenSSL、gzip、awk 和 GNU coreutils。生产机从当前 Compose 服务读取容器 ID 和实际库名。演练只使用指定的本地备份和新建的断网 MySQL 8.4 容器，不连接生产数据库。

### 5.1 每日备份

```bash
# 从项目根目录运行。DB_NAME 作为库名的二次核对，必须与实际环境一致。
DB_NAME=foodview EXPECTED_FLYWAY_VERSION=3 bash scripts/database.sh backup
```

可将工作目录和上述命令写入运维账号的 cron，每天 03:30 执行。默认读取 `.env.prod` 和 `docker-compose.prod.yml`，可通过 `ENV_FILE` 和 `COMPOSE_FILE` 指定路径。默认备份根目录是 `/var/backups/foodview`，可用 `BACKUP_DIR` 覆盖。使用单库一致性快照，备份时避免 DDL 变更。需预留临时 SQL 解压和排序空间。

每次生成独立目录。仅将含完整 `SHA256SUMS` 的目录视作备份完成。目录还含压缩数据、来源库名、导出前后核对的实际迁移版本、表清单、逐表记录数及全部记录摘要。校验值用于检测误选和损坏，仍需限制备份访问并保留受保护的异机副本。日常备份保留至少 14 天，确认有较新可恢复副本后再按运维策略清理。应急快照独立保留。

### 5.2 隔离演练

```bash
# 替换为完整备份目录。EXPECTED_FLYWAY_VERSION 应取目标发布版本的最高迁移号。
export DB_NAME=foodview EXPECTED_FLYWAY_VERSION=3
export EXPECTED_MIN_ACCOUNTS=1 WAIT_TIMEOUT_SEC=120
bash scripts/database.sh drill /var/backups/foodview/替换为备份目录
```

导入前核对文件完整性、来源库、目标版本和记录摘要。导入命令显式指定库名。旧格式的裸 SQL 压缩包或带切库语句的导出不能直接用于此流程。仅恢复由本脚本生成、来源可信的备份。临时容器按 ID 清理。验证范围包括 Flyway 最新版本、失败迁移数、账号数量、会话表、通知表及重新导出的数据与备份清单是否一致。

### 5.3 生产灾难恢复

仅在人工批准的停写窗口由运维人员执行。先停止其他写入源，确认目标环境、完整备份目录、当前迁移版本和最低账号数。备份包含账号与会话，恢复历史数据前须评估旧凭据重新生效风险并制定会话处置方案。

```bash
DB_NAME=foodview EXPECTED_FLYWAY_VERSION=3 EXPECTED_MIN_ACCOUNTS=1 \
  bash scripts/database.sh restore /var/backups/foodview/替换为备份目录
```

1. 脚本在停服前比对目标容器、当前库的 Flyway 版本与失败记录、账号下限和备份中的基础表清单，再隔离演练。版本不同、缺表或多表均中止，后端继续运行。需保证整个窗口内没有 DDL 变更。表名一致不保证列结构完全相同，须另行核对迁移历史。
2. 输入库名确认后再次核对目标，停止后端，按当前库实际版本生成应急快照，在另一个隔离容器试恢复应急快照。预留两个演练实例及解压空间。任何停服后的检查失败都应保持停写并由运维排查。
3. 写入前最后一次复核目标。导入后重新比对清单，失败则不启动后端。MySQL DDL 无法整批回滚。版本不符、迁移历史损坏、空库或严重缺表不适用此原地恢复流程。此时应保全原库，在独立环境验证备份与匹配的应用版本，另行审批迁移或切换方案，不要清空原库或删除数据卷。
4. 确认数据后输入 `YES` 启动后端。脚本等待容器健康检查通过。按 §3.3 核对反向代理、登录和关键业务读取，再恢复外部访问。启动超时需检查后端日志，不能视为恢复成功。

### 5.4 在本机回归备份与恢复

在含生产编排的仓库根目录执行。脚本通过 Nginx 检查管理端点的对外可见性。后端直连路径由账号集成测试另行核对。需要 Docker Compose v2、Bash、GNU sed、curl 以及 §5 的工具。脚本只接受本机已构建的镜像，使用全新项目、临时卷、合成账号和回环地址上的随机端口。请在开发机运行，勿传入生产配置或业务备份。

```bash
docker compose --env-file .env.prod.example -p fvregression -f docker-compose.prod.yml build backend nginx
docker image inspect mysql:8.4 >/dev/null || docker pull mysql:8.4
TEST_BACKEND_IMAGE=fvregression-backend TEST_NGINX_IMAGE=fvregression-nginx bash scripts/test-database.sh 3
```

最后一个参数须与镜像内最新 Flyway 迁移一致。示例使用 V3。只有 V2 时传 `2`，后续版本按实际迁移号调整。脚本依次检查服务暴露范围、备份完整性、错误目标库、版本和表集合、失败迁移、最少账号数及演练超时。每次拒绝后检查服务启动时间、数据标记和代理健康状态。成功恢复需同时看到应急快照、原始数据标记和恢复后的健康响应。V3 及以上还会创建合成食堂、档口、菜品和绑定员工。备份后将价格从 750 分改为 990 分，每次拒绝都应保留 990 分。恢复后检查绑定关系，数据库和公开详情都应回到 750 分。脚本退出时清理本次项目和临时快照，保留镜像供复跑。

该回归不检验线上证书、外部域名或真实灾备介质。生产恢复仍按 §5.3 由运维分两次确认。

---

## 6. 常见问题排查

- **后端启动报 `foodview.jwt.secret must be configured with at least 32 UTF-8 bytes`**：检查 `.env.prod` 中 `JWT_SECRET` 长度并重新执行 `up -d`。
- **Flyway 迁移校验失败**：确认未手动修改已提交迁移脚本；先定位失败版本，使用独立临时数据库复现，保留原始卷及迁移记录。
- **微信登录提示“登录暂不可用”**：核对 `WECHAT_APP_ID` / `WECHAT_APP_SECRET` 与服务器出网 `api.weixin.qq.com:443` 连通性；失败时前端应保持访客只读态。
