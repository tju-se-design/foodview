# 食见（FoodView）基础演示种子数据准备说明

> **适用环境**：仅本地开发、联调与答辩演示。严禁在生产环境导入，脚本会清空业务表。
> **数据性质**：全部为合成脱敏数据，不含真实个人信息、真实 openid 或真实凭据。

## 1. 用途与前提

对应 `docs/MILESTONES.md` 的 `M1-5` 与 Issue #46，提供一套可重复导入的基础演示数据，用于覆盖：

- 跨食堂同名菜品（按菜名检索、按 `dish_archive` 汇总票数与评分）
- 供应与上架状态（在售、当日售罄、跨日售罄、限时、下架）
- 跨档口权限边界（不同员工绑定不同档口，越权写操作返回 403）

前提：数据库已完成 Flyway 迁移至 `V5.1`（`V2__account.sql`、`V3__dish.sql`、`V4__feedback.sql`、`V5__cocreation.sql`、`V5_1__dish_last_supplied_on.sql`）。脚本不修改 `flyway_schema_history`，也不新增表，因此不影响空库迁移验收与备份恢复演练。

## 2. 导入方式

在仓库根目录执行（按 `docker-compose.yml` 的本地开发库配置，按需替换库名与账号）：

```bash
# 方式一：宿主机安装了 mysql 客户端，且开发库按 docker-compose.yml 映射到 3306
mysql -h127.0.0.1 -ufoodview -pfoodview foodview < scripts/demo-seed.sql

# 方式二：从 MySQL 容器内导入
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$MYSQL_DATABASE"' < scripts/demo-seed.sql
```

脚本按依赖顺序清理业务表并重建固定 ID 数据，可重复执行；执行后 `user_session` 被清空，此前签发的 token 立即失效，需要重新登录。

## 3. 账号清单

内部账号统一密码 `DevPass#2026`（BCrypt 哈希已写入脚本，与 dev profile 的 `dev-login` 默认密码一致），`must_change_password=0`，可直接登录；学生账号用 `dev-login` 或微信 stub 登录。

| 账号标识 | 角色 | 绑定关系 | 登录方式 | 演示用途 |
| --- | --- | --- | --- | --- |
| `dev_mock_student_demo` | STUDENT | 无 | dev-login / 微信 stub | 首评、投想尝票、查看我的反馈 |
| `dev_mock_student_lin` | STUDENT | 无 | dev-login / 微信 stub | 提交带问题评价并同步建单 |
| `dev_mock_student_zhou` | STUDENT | 无 | dev-login / 微信 stub | 举报他人评价 |
| `operator_demo` | OPERATOR | 无 | internal-login | 运营待审队列、审核建议与举报 |
| `canteen_admin_demo` | CANTEEN_ADMIN | 一食堂 | internal-login | 食堂督办、上架/下架 |
| `stall_demo` | STALL_STAFF | 一食堂 · 家常菜窗（档口 1） | internal-login | 改价、供应维护、受理本档工单 |
| `stall_demo_2` | STALL_STAFF | 二食堂 · 家常菜窗（档口 3） | internal-login | 跨档口权限对照 |
| `school_admin_demo` | SCHOOL_ADMIN | 无 | internal-login | 校方督办 |

`dev-login` 仅在本地 `dev` profile 开启（`foodview.dev-login.enabled=true`），使用 `mockAccountKey` 字段；小程序端走微信 stub 登录时可用对应 `wechat_openid`。生产构建不含该入口，请求 `/api/auth/dev-login` 返回 404。

## 4. 数据场景对照

| 场景 | 种子数据 | 可验证行为 |
| --- | --- | --- |
| 跨食堂同名菜品 | `dish_archive=1`「番茄炒蛋」同时供应于一食堂档口 1（`stall_dish=1`，1200 分）与二食堂档口 3（`stall_dish=3`，1350 分） | 跨食堂按菜名搜索返回两条；想尝票按 `dish_archive` 汇总不跨档口重复累加 |
| 当日有售、可评价 | `stall_dish=1,2,4,6` 的 `last_supplied_on=CURDATE()` | 学生可对档口 1 的番茄炒蛋首评；评价后公开评分刷新 |
| 当日售罄仍可评价 | `stall_dish=2`「红烧肉」`SOLD_OUT` 且当日供应 | 按 #45/#50 判据允许评价 |
| 跨日售罄拒评 | `stall_dish=3`「番茄炒蛋」`SOLD_OUT` 且 `last_supplied_on=昨日` | 提交评价返回 `409/409`，不新增评价、工单或日志 |
| 限时供应 | `stall_dish=4`「葱油拌面」`REGULAR_LIMITED`，时间窗口为当前前后 | 展示限时标识与起止时间；到期自动转售罄 |
| 已下架菜品 | `stall_dish=5`「麻辣香锅」`OFF_SHELF` | 不出现在公开列表，详情直访返回 404，不计入食堂价格区间 |
| 改价与价格区间 | `price_history` 预置 2 条；一食堂公开价 900~1800 分，二食堂 1350~1750 分 | 员工改价后写价格历史并刷新食堂价格区间 |
| 跨档口权限 | `stall_demo` 绑定档口 1，`stall_demo_2` 绑定档口 3 | 用 `stall_demo` 改档口 3 的菜品或受理二食堂工单返回 403 |
| 反馈闭环与督办 | `review=2` 关联 `feedback_ticket=1`（`PENDING`，含 `ticket_log=1`）、`content_report=1`（`PENDING`） | 档口受理/回复、校方督办、运营审核举报 |
| 想尝票汇总 | `want_vote` 共 3 条，其中 2 条指向 `dish_archive=1` | 按菜品档案去重统计票数 |

## 5. 演示前自查

1. 确认后端健康检查与公开目录接口正常：`curl -s http://localhost:8080/api/actuator/health`、`curl -s http://localhost:8080/api/ping`。
2. 用 `operator_demo` 以外的角色分别打开 H5 与小程序，核对访客态仅可读、匿名评价被拦截并引导登录。
3. 三个 M1 核心画面：访客查食堂与跨食堂搜菜；学生五维首评与「我的反馈」；员工改价与供应维护、跨档口 403。
4. 演示前有改动过数据库时，重新执行 `scripts/demo-seed.sql` 恢复基线。
