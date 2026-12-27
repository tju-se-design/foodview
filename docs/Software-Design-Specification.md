# 食见（FoodView）概要与详细设计规约

| 文档属性 | 内容 |
| --- | --- |
| **文档编号** | `FV-SDS-001` |
| **版本号** | `v1.1`（含概要设计与核心构件详细设计） |
| **状态** | 待评审签字 |
| **依据基线** | `docs/SRS.md`（`FV-SRS-001 v1.0`）、`docs/ADR.md`、`docs/PLAN.md`、`CONVENTION.md` |
| **关联文档** | [ADR-001 架构决策记录](ADR.md) · [API 契约文档](API-Contract.md) · [迭代与里程碑规划](MILESTONES.md) · [测试计划](TEST-PLAN.md) |

---

## 1. 引言与设计范围

### 1.1 编写目的

本规约面向食见（FoodView）后端开发、前端开发、测试与课程评审人员，将需求规约（`FV-SRS-001 v1.0`）中的 24 条 P0 需求、3 条 P1 需求及非功能指标（`NFR-501 ~ NFR-509`）转化为可落地的总体架构、技术选型、模块契约、数据库表结构、部署视图与横切安全机制设计。

关于为何采用模块化单体而非微服务架构，见 [ADR.md](ADR.md)；具体 HTTP 接口路径、入参出参字段与错误码契约，见 [API-Contract.md](API-Contract.md)。本文聚焦系统结构、数据模型与运行时机制，不重复展开架构路线辩论与逐接口 JSON 报文。

### 1.2 现状与规划态边界说明

为避免文档与代码仓库脱节，本规约严格区分**当前已落地骨架**与**概要设计目标态**：

- **已落地骨架（`main` 基线）**：Spring Boot 4.1.2 后端工程（含 `ApiResponse`、`ErrorCode`、`BizException`、`GlobalExceptionHandler`、`PingController` 与 `MockMvc` 单元测试）、uni-app 前端双端工程（含 `src/request/index.ts`、`src/api/ping.ts`、Vite `/api` 代理）、Docker Compose MySQL 8.4 配置及 GitHub Actions 双端 CI 流水线。
- **账号与公共层**已随 #24 合入主线，包含账号、通知、Spring Security + JWT 和 V2。V3～V6 迁移、P2～P5 的业务功能及跨域联调待推进。
- **演进扩展位（Phase 2 按阈值接入）**：RabbitMQ、Redis、对象存储（OSS）与 `springdoc-openapi`；当前 `backend/pom.xml` 中均未引入，本文明确其接入时机与边界。

---

## 2. 系统总体架构与技术选型

### 2.1 总体分层架构

食见采用前后端分离的四层模块化单体架构：多端接入层基于 uni-app 一套代码编译输出 H5（兼容移动端与 PC 宽屏）与微信小程序；接入代理层在开发期由 Vite 代理转发 `/api`，生产期由 Nginx 终止 TLS 并反代；后端应用层在单一 Spring Boot 进程内按业务域隔离为五个自治模块，并通过 MyBatis-Plus 与 MySQL 8.4 完成事务持久化；外部集成点为微信开放平台授权接口，同时为 RabbitMQ、Redis 与对象存储预留演进接口位。

![食见 FoodView 系统总体架构图](assets/sds/system-architecture.png)

### 2.2 技术栈选型与依据

| 层次 | 选型方案 | 版本 / 形态 | 现状 | 选型依据与关键约束 |
| --- | --- | --- | --- | --- |
| **多端前端框架** | uni-app（Vue 3 + Vite + TypeScript） | Vue `3.5.45` / Vite `5.2.8` / TS `4.9.5` / pnpm `12` | 已落地 | 一套代码同时输出 H5（移动端 + PC 宽屏）与微信小程序，契合学生移动端高频评价与食堂/校方管理员 PC 宽屏看板的双重场景；`@dcloudio/*`、`vite`、`typescript`、`vue-tsc` 锁定模板套装，避免单包升级破坏编译。 |
| **前端状态与样式** | Pinia + 纯 CSS（`rpx` + `@media`） | Pinia `3.0.3` | 已落地 | 轻量维护登录态与角色视图；通过 `rpx` 适配移动端、通过 `@media` 断点适配 PC 管理视图；暂不引入重型 UI 组件库以控制微信小程序主包 `<= 2MB`（`SRS C1`），超限页面放入 `subPackages`。 |
| **前端网络层** | 自封装 `src/request/index.ts` | 基于 `uni.request` | 已落地，含会话拦截 | 页面严禁直调 `uni.request` 或 DOM API；H5 使用相对路径 `/api` 规避硬编码主机名，小程序通过 `VITE_API_BASE` 指向已备案 HTTPS 域名。 |
| **后端应用框架** | Java + Spring Boot（模块化单体） | JDK `25` / Spring Boot `4.1.2` / Maven `3.10` | 已落地 | 团队熟悉度高、生态完善；Boot 4.1 提供 `spring-boot-starter-webmvc` 与 `spring-boot-starter-flyway`，支持本地声明式事务与低成本单元测试；Maven 为唯一构建工具。 |
| **认证与授权** | Spring Security + OAuth2 Resource Server（JWT） | `spring-boot-starter-security` + `spring-boot-starter-security-oauth2-resource-server` | 鉴权底座已落地 | 使用 Spring 官方内置 `NimbusJwtEncoder` 签发与资源服务器验签，避免引入第三方 `jjwt` 维护风险；JWT 有效期 7 天，服务端在 `user_session` 记录签发与吊销；数据范围不写进 Token，由 `DataScopeChecker` 实时查库防越权。 |
| **数据访问与迁移** | MyBatis-Plus + Flyway | MyBatis-Plus `3.5.18` / Flyway | 已落地至 V2 | 简单 CRUD 复用 `BaseMapper` 与分页插件，复杂聚合看板 SQL 落盘至 `resources/mapper/*.xml` 便于审查与调优；禁用 `ddl-auto`，所有表结构变更走递增 Flyway 脚本并坚持空库重放校验。 |
| **关系型数据库** | MySQL（Docker 容器化） | MySQL `8.4`（`utf8mb4_0900_ai_ci`） | 已落地 | 支持高并发事务、复合索引与窗口/聚合查询；单库足以支撑 1 万学生 / 日均 5 万请求 / 峰值 100 QPS 的课程设计量级。 |
| **外部集成点** | 微信开放平台 `jscode2session` | HTTPS 服务端调用 | 客户端已实现，真实微信联调待验 | 满足学生免填表微信授权登录（`FR-611`）；服务端使用 `code + appid + secret` 换取 `openid`，失败或用户拒绝时清晰降级为访客只读态（`UC-601` 备选流 2a/2b、`SRS §3.3`）。 |
| **异步消息中间件** | **RabbitMQ** | 演进组件（Phase 2） | 未引入（预留演进位） | 一期（100 QPS）采用 `@Scheduled` 扫表 + Spring `ApplicationEventPublisher` 处理 48h/72h 超时、7 天自动关闭与试供到期，避免 5 人团队维护 Broker 集群；待接入微信订阅消息异步推送、需要秒级精准延迟队列（TTL + 死信交换机 DLX）或演进微服务事件解耦时平滑引入。 |
| **缓存与防刷** | **Redis** | 演进组件（Phase 2） | 未引入（预留演进位） | 一期 1 万学生规模下 MySQL 索引查询可满足 `P95 <= 500ms`；当看板重查询或高频投票出现热点压力时，引入 Redis 缓存菜品档案摘要与看板聚合结果，并提供滑动窗口限流。 |
| **对象存储** | **阿里云 OSS（S3 兼容抽象）** | 演进组件（P1 `FR-218`） | 未引入（预留演进位） | 一期不将图片落盘至应用容器本地磁盘（防止容器重建丢图且难以多副本扩展）；实现 P1 附图评价时定义 `ObjectStorageService` 接口并接入 OSS 直传或服务端签名 URL。 |
| **接口文档与契约** | **springdoc-openapi + openapi-typescript** | 候选工具 | 未引入（人工契约先行） | 当前以 `docs/API-Contract.md` 为唯一契约源；待 P1 业务 Controller 落地后引入 `springdoc-openapi` 自动生成 OpenAPI 3 JSON，并在开发 profile 暴露 Swagger UI 辅助联调。 |

---

## 3. 系统分层、模块职责与核心业务流程

### 3.1 代码分层与依赖方向

后端遵循**按业务域分包（Package by Feature）**原则，代码根包为 `com.foodview`，严禁按技术层把全部类平铺到顶层 `controller/`、`service/`、`entity/`。每个业务域内部维持清晰的四层职责：

```text
com.foodview.<domain>
├── controller/   HTTP 路由映射、参数 Bean Validation、@PreAuthorize 角色声明、调用 Service 并包装 ApiResponse
├── service/      事务边界（@Transactional）、核心状态机与业务不变量校验、跨模块仅暴露明确 Service 契约方法
├── mapper/       MyBatis-Plus BaseMapper 接口，仅允许本模块 Service 访问，严禁跨模块注入他域 Mapper
├── entity/       与数据表 1:1 对应的持久化对象（camelCase 自动映射 snake_case）
└── dto/ & vo/    请求入参（DTO）与面向特定角色裁剪后的响应对象（VO）
```

### 3.2 模块划分、所有权与跨模块契约

结合 `docs/PLAN.md` 的五人并行开发分工，系统将领域模型切分为 5 个高内聚模块，所有跨模块依赖必须经由下图中标注的显式 Service 契约，避免表级耦合：

![食见 FoodView 后端领域模块架构与跨模块契约图](assets/sds/module-architecture.png)

| 模块包名 | 负责人 | 覆盖需求（`FR/UC`） | 独占写表与 Migration | 错误码段 | 对外契约与约束边界 |
| --- | --- | --- | --- | --- | --- |
| `common/` & `account/` | P1 | `FR-611 ~ FR-613`、`NFR-506` | `V2__account.sql`（3 表） | 通用 + `1xxx` | 提供 `SecurityFilterChain`、`DataScopeChecker`（校验当前操作人是否归属目标食堂/档口）与 `NotificationService.notify(...)`；各业务域严禁自建通知表或绕过 `DataScopeChecker`。 |
| `dish/` & `shop/` | P2 | `FR-101 ~ FR-105`、`FR-511 ~ FR-512`、`FR-614` | `V3__dish.sql`（5 表） | `2xxx` | 独占 `stall_dish` 供餐状态机写入口；对外暴露 `startTrialSupply`、`finishTrialOffShelf`、`promoteTrialToRegular` 供 P4 调用，及档口归属/菜品存在性只读查询供 P3 调用。 |
| `feedback/` | P3 | `FR-211 ~ FR-218`、`NFR-503` | `V4__feedback.sql`（6 表） | `3xxx` | 维护五维评分聚合逻辑、问题条目 6 态不可逆状态机、48h/72h 超时判定与举报审核；对外提供菜品五维评分摘要查询供 P2/P4/P5 复用。 |
| `cocreation/` | P4 | `FR-321 ~ FR-325` | `V5__cocreation.sql`（5 表） | `4xxx` | 维护想尝票、新品建议审核、1~14 天试供活动、试供反馈与共创排名；涉及 `stall_dish` 上下架与试供态切换一律调 P2 契约，不直写 P2 表。 |
| `analytics/` | P5 | `FR-431 ~ FR-433`、运营待审只读聚合 | `V6__analytics.sql`（只读视图/复合索引，无业务写表） | `5xxx` | 纯只读聚合消费层；跨表统计严格区分 `dish_archive`（全校汇总不重复累加票数）与 `stall_dish`（按档口下钻）；聚合 P3 举报待审与 P4 建议待审提供统一运营待审列表视图。 |

### 3.3 核心业务流程与数据流向

系统最复杂的跨模块协作集中在两条主链路：**（1）学生评价建单、受理锁定与食堂管理员拒绝例外**；**（2）试供发起、定时到期下架排名与确认转正**。下图展示了请求从前端穿过鉴权过滤器、领域 Service 契约直至 MySQL 本地事务的完整交互时序：

![食见 FoodView 核心业务跨模块协作时序图](assets/sds/core-business-sequence.png)

关键数据流向与不变量控制点如下：

1. **五维评价与问题条目同步建单流（`UC-201 / UC-204 / UC-205 / UC-206`）**：
   - 学生提交五维评分后，`FeedbackService` 先经 P2 校验 `stall_dish` 为在架状态，再在同一 `@Transactional` 事务中写入 `review`（由 `(student_id, stall_dish_id, review_date)` 唯一索引兜底同日唯一）、在勾选问题类型时写入 `feedback_ticket`（初始 `PENDING`）及首条 `ticket_log`。
   - 档口员工或食堂管理员受理、开始处理并回复问题条目（仅 `PROCESSING -> REPLIED`，不允许从 `ACCEPTED` 跳过 `PROCESSING` 直接回复），前置经 `DataScopeChecker` 实时查库核对 `bound_stall_id / bound_canteen_id`；写库通过 `UPDATE feedback_ticket ... WHERE id=? AND status=? AND version=?` 乐观锁实现“首位受理人锁定”并发控制，防止两人同时受理覆盖。
   - **食堂管理员拒绝例外（`FR-215 / UC-205`）**：**仅本食堂管理员**可执行拒绝（档口员工无权拒绝）；当 `status IN ('PENDING', 'ACCEPTED')` 时，本食堂管理员无需是原 `handler_id` 即可执行拒绝（必填学生可见 `reject_reason`），但一旦进入 `PROCESSING` 则不可再拒绝。状态落库后同步调用 P1 `NotificationService.notify(...)` 写入学生站内通知。
2. **试供全生命周期与跨模块状态同步流（`UC-304 ~ UC-307`）**：
   - 食堂管理员发起试供（硬约束 `1 <= days <= 14`）时，`CoCreationService` 写入 `trial_supply(IN_PROGRESS)`，并在同一本地事务内调用 P2 `DishSupplyService.startTrialSupply(stallDishId)` 将**仅该档口**的 `stall_dish.supply_status` 切换为 `TRIAL_LIMITED`（不影响其他档口同名菜品）。
   - `@Scheduled` 定时任务每 5 分钟扫描 `status = 'IN_PROGRESS' AND end_at <= NOW()` 的试供记录，调用 P2 `finishTrialOffShelf(stallDishId)` 仅下架该档口菜品、置试供为 `ENDED` 并保留历史排名数据（规则：按 `dish_archive` 级想尝票数优先，同票按试供定向反馈五维均分排序）。未来引入 RabbitMQ 后，可将到期触发迁移至延迟队列以消除 5 分钟轮询延迟。
   - 食堂管理员确认转正（`UC-307`）后，置 `trial_supply.status = 'PROMOTED'` 并调用 P2 恢复该档口常规在售状态。

---

## 4. 数据库设计

### 4.1 实体关系模型（ER 图）

数据库名统一为 `foodview`，字符集 `utf8mb4`、排序规则 `utf8mb4_0900_ai_ci`，时区统一 `Asia/Shanghai`。全库共 19 张核心业务表，与需求分析核心领域类图（`docs/models/dish-domain.puml`）一一映射，按 `docs/PLAN.md` 约定从 `V2__account.sql` 起按负责人拆分为 `V2__account.sql ~ V5__cocreation.sql`（`V1` 预留基线位，`V6__analytics.sql` 用于补充分析型复合索引与演示基准脚本）：

![食见 FoodView 数据库核心 ER 图](assets/sds/database-er.png)

**全库统一建表规范（依据 `CONVENTION.md` 第 6 节）**：

- 表名与列名一律采用单数 `snake_case`；主键统一为 `id BIGINT NOT NULL AUTO_INCREMENT`。
- 所有表均包含 `created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP` 与 `updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP`（纯追加日志表可仅保留 `created_at`）。
- **逻辑外键策略**：不建物理外键级联删除（`ON DELETE CASCADE`），防止删评或运营合并菜品档案时误级联清理历史轨迹；引用完整性由业务 Service 事务与唯一约束保障。
- **金额存储策略**：所有菜品价格与历史价格统一以**整型“分”**（`INT UNSIGNED`，列名 `*_price_cents`）存储，彻底消除 `FLOAT/DOUBLE` 浮点精度误差。

### 4.2 逐域表结构、主外键与关键约束

#### 4.2.1 账号与通知域（`V2__account.sql`，P1 负责，3 张表）

| 表名 | 核心字段与类型 | 主键 / 逻辑外键 / 唯一约束 | 业务约束说明 |
| --- | --- | --- | --- |
| `account` | `id`, `account_type`（`STUDENT`/`INTERNAL`）, `role`（`STUDENT`/`STALL_STAFF`/`CANTEEN_ADMIN`/`SCHOOL_ADMIN`/`OPERATOR`）, `wechat_openid`（VARCHAR 64）, `username`（VARCHAR 64）, `password_hash`（VARCHAR 100）, `must_change_password`（TINYINT）, `nickname`（VARCHAR 64）, `bound_canteen_id`（BIGINT）, `bound_stall_id`（BIGINT）, `status`（`ACTIVE`/`DISABLED`）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_account_openid (wechat_openid)`<br>UK: `uk_account_username (username)`<br>索引 `idx_account_role_status (role, status)`<br>逻辑 FK: `bound_canteen_id -> canteen.id`, `bound_stall_id -> stall.id` | 学生凭 `wechat_openid` 登录且隐藏实名；内部账号仅由平台运营创建，仅存 BCrypt 摘要，首次登录强制改密；档口员工必须绑定 `bound_stall_id`（及所属食堂），食堂管理员必须绑定 `bound_canteen_id`。 |
| `user_session` | `id`, `account_id`, `jti`（VARCHAR 64）, `client_type`（`H5`/`MP_WEIXIN`）, `issued_at`, `expired_at`, `revoked_at`, `created_at` | PK: `id`<br>UK: `uk_session_jti (jti)`<br>索引 `idx_session_account_revoked (account_id, revoked_at)`<br>逻辑 FK: `account_id -> account.id` | 记录 JWT 签发与停用审计；当运营停用内部账号时可按 `account_id` 标记吊销，确保被停用账号即时失效（配合 `DataScopeChecker` 实时校验 `account.status`）。 |
| `notification` | `id`, `receiver_id`, `ticket_id`（可空）, `biz_type`（VARCHAR 32）, `title`（VARCHAR 120）, `content`（VARCHAR 500）, `is_read`（TINYINT DEFAULT 0）, `created_at` | PK: `id`<br>索引 `idx_noti_receiver_read_time (receiver_id, is_read, created_at DESC)`<br>逻辑 FK: `receiver_id -> account.id`, `ticket_id -> feedback_ticket.id` | 全站统一站内通知表，仅通过 P1 `NotificationService` 写入。 |

#### 4.2.2 食堂、档口与菜品档案域（`V3__dish.sql`，P2 负责，5 张表）

| 表名 | 核心字段与类型 | 主键 / 逻辑外键 / 唯一约束 | 业务约束说明 |
| --- | --- | --- | --- |
| `canteen` | `id`, `name`（VARCHAR 64）, `location`（VARCHAR 128）, `open_hours`（VARCHAR 128）, `description`（VARCHAR 500）, `min_price_cents`（INT）, `max_price_cents`（INT）, `status`（`OPEN`/`CLOSED`）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_canteen_name (name)` | 访客免登录首页概况数据源（`FR-511`）；`min/max_price_cents` 随在架菜品改价/上下架同步刷新。 |
| `stall` | `id`, `canteen_id`, `name`（VARCHAR 64）, `floor_location`（VARCHAR 64）, `open_hours`（VARCHAR 128）, `status`（`ACTIVE`/`INACTIVE`）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_stall_canteen_name (canteen_id, name)`<br>逻辑 FK: `canteen_id -> canteen.id` | 同食堂内档口名称唯一；仅所属食堂管理员可维护（`FR-105`）。 |
| `dish_archive` | `id`, `dish_name`（VARCHAR 64）, `category`（VARCHAR 32）, `description`（VARCHAR 500）, `status`（`ACTIVE`/`MERGED`）, `merged_into_id`（BIGINT 可空）, `created_at`, `updated_at` | PK: `id`<br>逻辑 FK: `merged_into_id -> dish_archive.id` | 全校唯一菜品概念聚合锚点（汇总跨档口公开五维均分、想尝票与试供排名）；运营合并争议菜品档案（`FR-614`）时将源档案置 `MERGED`、写入 `merged_into_id`，并在事务内重定向关联 `stall_dish` 与去重迁移 `want_vote`。 |
| `stall_dish` | `id`, `stall_id`, `dish_archive_id`, `price_cents`（INT UNSIGNED）, `supply_status`（`AVAILABLE`/`SOLD_OUT`/`REGULAR_LIMITED`/`TRIAL_LIMITED`/`OFF_SHELF`）, `listing_status`（`LISTED`/`OFF_SHELF`）, `limited_start_at`（DATETIME 可空）, `limited_end_at`（DATETIME 可空）, `version`（INT DEFAULT 0）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_stall_dish (stall_id, dish_archive_id)`<br>逻辑 FK: `stall_id -> stall.id`, `dish_archive_id -> dish_archive.id` | 同一档口下同一菜品档案仅有一条在售/在管记录；限时/试供状态必须满足 `limited_start_at < limited_end_at`；常规限时到期自动置 `SOLD_OUT`，试供到期自动置 `OFF_SHELF`。 |
| `price_history` | `id`, `stall_dish_id`, `old_price_cents`（INT UNSIGNED）, `new_price_cents`（INT UNSIGNED）, `operator_id`（BIGINT）, `changed_at`（DATETIME）, `created_at` | PK: `id`<br>逻辑 FK: `stall_dish_id -> stall_dish.id`, `operator_id -> account.id` | 每次更新 `stall_dish.price_cents` 必须在同一本地事务中追加本表，只增不改，支撑 `FR-432` 价格变动回查。 |

#### 4.2.3 结构化反馈、督办与内容审核域（`V4__feedback.sql`，P3 负责，6 张表）

| 表名 | 核心字段与类型 | 主键 / 逻辑外键 / 唯一约束 | 业务约束说明 |
| --- | --- | --- | --- |
| `review` | `id`, `student_id`, `stall_dish_id`, `dish_archive_id`（冗余加速聚合）, `review_date`（DATE）, `taste_score`, `price_score`, `portion_score`, `supply_score`, `hygiene_score`（均 TINYINT 1~5）, `content`（VARCHAR 1000）, `problem_types`（JSON 数组）, `is_edited`（TINYINT DEFAULT 0）, `visibility_status`（`VISIBLE`/`HIDDEN_BY_REPORT`/`DELETED_BY_USER`）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_review_student_dish_date (student_id, stall_dish_id, review_date)`<br>逻辑 FK: `student_id -> account.id`, `stall_dish_id -> stall_dish.id` | 五维评分全部必填（`CHECK 1..5` + 应用层校验）；同学生同档口同菜品同日仅 1 条（`FR-213`）；编辑后置 `is_edited=1`；删除后置 `DELETED_BY_USER` 并解除问题条目外键引用。 |
| `review_image` | `id`, `review_id`, `image_url`（VARCHAR 512）, `sort_order`（TINYINT）, `created_at` | PK: `id`<br>逻辑 FK: `review_id -> review.id` | P1 需求 `FR-218` 预留表，单条评价最多 3 张附图；OSS 接入前不产生写入。 |
| `feedback_ticket` | `id`, `review_id`（BIGINT 可空）, `stall_dish_id`, `stall_id`, `canteen_id`（冗余加速权限与看板）, `author_id`, `problem_types`（JSON）, `status`（`PENDING`/`ACCEPTED`/`PROCESSING`/`REPLIED`/`CLOSED`/`REJECTED`）, `handler_id`（BIGINT 可空）, `submitted_at`, `accepted_at`, `first_replied_at`, `closed_at`, `reply_content`（VARCHAR 1000）, `reject_reason`（VARCHAR 500）, `is_escalated`（TINYINT DEFAULT 0）, `version`（INT DEFAULT 0）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_ticket_review (review_id)`（MySQL 允许多个 NULL，删评解绑后置 NULL 不冲突）<br>逻辑 FK: `review_id -> review.id`, `stall_id -> stall.id`, `author_id -> account.id`, `handler_id -> account.id` | 不可逆 6 态机；`version` 乐观锁保护受理锁定与状态迁移；按 `NFR-503` 严格“超过”口径，48h 受理超时由 `status='PENDING' AND submitted_at < NOW() - INTERVAL 48 HOUR` 判定，72h 首次回复超时由 `status IN ('ACCEPTED','PROCESSING') AND accepted_at < NOW() - INTERVAL 72 HOUR` 判定（刚满时限不算超时，进入处理中不重置计时）。 |
| `ticket_log` | `id`, `ticket_id`, `from_status`, `to_status`, `operator_id`, `public_note`（VARCHAR 500）, `internal_remark`（VARCHAR 500）, `created_at` | PK: `id`<br>逻辑 FK: `ticket_id -> feedback_ticket.id`, `operator_id -> account.id` | 每次状态流转必写一条追加记录；`internal_remark` 严禁向学生/访客 DTO 序列化返回（`NFR-506`）。 |
| `ticket_supervision` | `id`, `ticket_id`, `supervisor_id`, `overdue_stage`（`ACCEPT_48H`/`REPLY_72H`）, `note`（VARCHAR 500）, `supervised_at`, `created_at` | PK: `id`<br>逻辑 FK: `ticket_id -> feedback_ticket.id`, `supervisor_id -> account.id` | 仅校方管理员可写（`FR-216`），写入同时更新 `feedback_ticket.is_escalated = 1`，严禁篡改 `feedback_ticket.status` 或 `reply_content`。 |
| `content_report` | `id`, `review_id`, `reporter_id`, `report_type`（`SPAM`/`ABUSE`/`OFF_TOPIC`/`FALSE_INFO`）, `report_desc`（VARCHAR 500）, `audit_status`（`PENDING`/`APPROVED_HIDE`/`REJECTED`）, `auditor_id`（BIGINT 可空）, `audit_reason`（VARCHAR 500）, `audited_at`, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_report_review_reporter (review_id, reporter_id)`<br>逻辑 FK: `review_id -> review.id`, `reporter_id -> account.id`, `auditor_id -> account.id` | 防止同一学生重复恶意举报同一评价；运营审核通过（`APPROVED_HIDE`）时在事务内将 `review.visibility_status` 置为 `HIDDEN_BY_REPORT`。 |

#### 4.2.4 菜单共创域（`V5__cocreation.sql`，P4 负责，5 张表）

| 表名 | 核心字段与类型 | 主键 / 逻辑外键 / 唯一约束 | 业务约束说明 |
| --- | --- | --- | --- |
| `want_vote` | `id`, `student_id`, `dish_archive_id`, `created_at` | PK: `id`<br>UK: `uk_want_vote (student_id, dish_archive_id)`<br>逻辑 FK: `student_id -> account.id`, `dish_archive_id -> dish_archive.id` | 每人每菜品档案最多一票，取消投票直接物理删除该行（`FR-321`）；绑定 `dish_archive_id` 避免跨档口重复计数。 |
| `dish_proposal` | `id`, `student_id`, `expected_stall_id`（BIGINT 可空）, `proposed_name`（VARCHAR 64）, `description`（VARCHAR 500）, `review_status`（`PENDING`/`APPROVED`/`REJECTED`）, `reject_reason`（VARCHAR 500）, `auditor_id`（BIGINT 可空）, `audited_at`, `created_at`, `updated_at` | PK: `id`<br>逻辑 FK: `student_id -> account.id`, `expected_stall_id -> stall.id`, `auditor_id -> account.id` | 学生提交新品建议先进入 `PENDING`，仅平台运营审核通过（`APPROVED`）后对外公开并接受投票（`FR-322`）。 |
| `proposal_vote` | `id`, `proposal_id`, `student_id`, `created_at` | PK: `id`<br>UK: `uk_proposal_vote (proposal_id, student_id)`<br>逻辑 FK: `proposal_id -> dish_proposal.id`, `student_id -> account.id` | 新品建议票独立于 `want_vote`，每人每条已通过的新品建议限投一票。 |
| `trial_supply` | `id`, `stall_dish_id`, `dish_archive_id`（冗余加速排名）, `creator_id`, `start_at`, `end_at`, `description`（VARCHAR 500）, `status`（`IN_PROGRESS`/`ENDED`/`PROMOTED`）, `ended_at`, `promoted_at`, `created_at`, `updated_at` | PK: `id`<br>逻辑 FK: `stall_dish_id -> stall_dish.id`, `creator_id -> account.id` | 试供时长硬限制 `start_at < end_at` 且持续时长在 `1 ~ 14 天`（`24 ~ 336 小时`，按精确时间戳校验，避免 `DATEDIFF` 忽略时分秒导致的边界误差），且同一 `stall_dish_id` 不可同时存在两条 `IN_PROGRESS` 试供（应用层加锁校验）。 |
| `trial_feedback` | `id`, `trial_supply_id`, `student_id`, `taste_score`, `price_score`, `portion_score`, `supply_score`, `hygiene_score`（均 TINYINT 1~5）, `want_promote`（TINYINT 0/1）, `comment`（VARCHAR 500）, `created_at`, `updated_at` | PK: `id`<br>UK: `uk_trial_feedback (trial_supply_id, student_id)`<br>逻辑 FK: `trial_supply_id -> trial_supply.id`, `student_id -> account.id` | 每位学生在单次试供活动中限提交 1 条试供定向反馈（重复提交由 `UK` 兜底返回 `409 / 4005`，与 `API-Contract.md` 一致），不与常规 `review` 混表污染常规评分统计。 |

### 4.3 关键复合索引设计

围绕核心查询路径（`NFR-501` P95 `<= 500ms`）、超时定时扫描与多维聚合看板（`FR-431`），设计如下核心复合索引（随各域脚本及 `V6__analytics.sql` 创建）：

| 所在表 | 索引名 | 索引列（最左前缀顺序） | 服务场景与性能收益 |
| --- | --- | --- | --- |
| `dish_archive` | `idx_archive_status_name` | `(status, dish_name)` | 跨食堂按菜名搜索（`FR-101`）过滤已合并档案并加速前缀检索。 |
| `stall_dish` | `idx_stall_dish_listing_status` | `(listing_status, supply_status, stall_id)` | 搜索结果过滤下架菜品、将售罄菜品排在在售后方（`FR-101`）及食堂菜品列表页。 |
| `stall_dish` | `idx_stall_dish_limited_end` | `(supply_status, limited_end_at)` | `@Scheduled` 定时扫描到期的 `REGULAR_LIMITED` 菜品自动转售罄，避免全表扫描。 |
| `price_history` | `idx_price_history_dish_time` | `(stall_dish_id, changed_at DESC)` | 菜品详情与看板回查价格变动时间线（`FR-432`），避免 `filesort`。 |
| `review` | `idx_review_dish_vis_time` | `(stall_dish_id, visibility_status, created_at DESC)` | 菜品详情页分页拉取可见评价及实时聚合档口五维均分。 |
| `review` | `idx_review_archive_vis_date` | `(dish_archive_id, visibility_status, review_date)` | 食堂/校方按日周月聚合看板（`FR-431`）与全校菜品档案均分汇总。 |
| `feedback_ticket` | `idx_ticket_canteen_status_sub` | `(canteen_id, status, submitted_at)` | 食堂管理员按状态筛选本食堂待办及 48h 受理超时扫描（`NFR-503`）。 |
| `feedback_ticket` | `idx_ticket_status_acc` | `(status, accepted_at)` | 72h 首次回复超时扫描及校方超时督办列表筛选（`FR-216`）。 |
| `feedback_ticket` | `idx_ticket_author_time` | `(author_id, created_at DESC)` | 学生查看个人提交反馈处理进度（`UC-203`）。 |
| `content_report` | `idx_report_status_time` | `(audit_status, created_at ASC)` | 平台运营统一待审队列按 FIFO 拉取待审举报（`FR-217`）。 |
| `dish_proposal` | `idx_proposal_status_time` | `(review_status, created_at ASC)` | 平台运营拉取待审新品建议与前台展示已通过建议列表（`FR-322`）。 |
| `trial_supply` | `idx_trial_status_end` | `(status, end_at)` | 定时任务扫描到期试供自动下架与生成历史共创排名（`FR-323 / FR-324`）。 |
| `notification` | `idx_noti_receiver_read_time` | `(receiver_id, is_read, created_at DESC)` | 顶部未读红点计数与站内通知列表分页。 |

---

## 5. 部署架构与运行视图

系统严格区分开发期与生产期的容器化边界（依据 `CONVENTION.md` 第 2 节与第 8 节）：

![食见 FoodView 开发环境与生产部署架构图](assets/sds/deployment-architecture.png)

- **本地开发环境**：应用进程驻留宿主机以保持 Vite 热更新与 Spring Boot 快速重启（`mvn spring-boot:run` 监听 `8080`，H5 Vite 监听 `5173` 并代理 `/api`，微信小程序开发者工具直连 `http://localhost:8080/api`）；仅 MySQL 8.4 运行在 Docker 容器中（`docker-compose.yml`，命名卷 `foodview-mysql-data`）。凡涉及 Flyway 表结构变更，提交 PR 前必须执行 `docker compose down -v && docker compose up -d` 完成空库重放校验。
- **生产单机容器化部署**：待获取云服务器后新增 `backend/Dockerfile` 与 `docker-compose.prod.yml`。公网仅开放 Nginx 的 `80/443` 端口（TLS 终止后同时托管 H5 静态构建产物并反向代理 `/api/**` 至内网 `foodview-backend:8080`，屏蔽非 `/api/actuator/health` 路径）；MySQL 容器仅绑定 Docker 内网不暴露公网端口，宿主机通过定时 `mysqldump` 每日冷备；微信小程序真机配置已备案 HTTPS 合法域名。
- **敏感凭据注入**：生产环境的 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET` 全部通过容器环境变量注入，严禁出现在代码库或镜像层中。

### 5.1 部署节点、制品与网络拓扑清单

| 节点 / 构造型 | 部署位置与运行环境 | 承载制品（`<<artifact>>`） | 通信协议与开放端口 | 安全与容错边界 |
| --- | --- | --- | --- | --- |
| `<<device>>` 学生/访客终端 | 用户手机浏览器或 PC 浏览器 | 远程加载 H5 SPA（`frontend/dist/build/h5`） | `HTTPS :443` 访问 Nginx | 仅访问公开面与已鉴权接口；生产包构建期已剔除开发测试登录 |
| `<<device>>` 微信小程序客户端 | 微信 App 运行时（近两年主流基础库） | 微信小程序主包（`<= 2MB`，`SRS C1`）+ 分包 | `HTTPS :443` 访问已备案域名 | 小程序后台配置合法 `request` 域名；拒绝授权降级为访客只读 |
| `<<device>>` Linux 云服务器 | 单机 Ubuntu + Docker Engine | `docker-compose.prod.yml`（网桥 `foodview-net`） | 宿主机防火墙仅开放 `80/443` | 严禁暴露 `8080` 与 `3306` 至公网；凭据通过宿主机 `.env` 注入 |
| `<<executionEnvironment>>` Nginx 容器 | 云服务器 Docker 内网 | H5 静态构建包 + TLS 1.3 证书配置 | 入站 `80 -> 443`；出站 `HTTP :8080` | 托管静态资源，`/api/**` 反代后端，屏蔽除 `/api/actuator/health` 外的管理端点 |
| `<<executionEnvironment>>` `foodview-backend` 容器 | 云服务器 Docker 内网 | `app.jar`（JDK 25 / Spring Boot 4.1）+ Flyway `V2~V6` | 仅监听内网 `:8080`；出站 `JDBC :3306` & `HTTPS :443` | 启动时自动执行 Flyway 迁移；定时任务幂等运行；提供 `/api/actuator/health` 探针 |
| `<<executionEnvironment>>` MySQL 8.4 容器 | 云服务器 Docker 内网 | `foodview` 库（`utf8mb4_0900_ai_ci`）+ 宿主机数据盘卷 | 仅允许 `foodview-backend` 访问 `:3306` | 宿主机 `cron` 每日 `mysqldump` 冷备至独立备份目录 |
| `<<external service>>` 微信开放平台 | 外部公网服务（`api.weixin.qq.com`） | `jscode2session` 认证接口 | 后端出站 `HTTPS :443` | 服务端持 `appid/secret` 换取 `openid`；超时或失败返回明确提示并保持访客只读 |

### 5.2 从零复现与演示环境切换约束

- **本地演示快速启动**：执行 `docker compose up -d` 启动 MySQL 8.4 -> `cd backend && ./mvnw spring-boot:run` 自动完成 Flyway 建表并监听 `8080` -> `cd frontend && pnpm install --frozen-lockfile && pnpm dev:h5` 启动 H5，并通过 `pnpm dev:mp-weixin` 在微信开发者工具打开 `frontend/dist/dev/mp-weixin`。
- **生产/答辩演练部署**：在 Linux 云服务器配置环境变量（`DB_*`、`JWT_SECRET`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`）后执行 `docker compose -f docker-compose.prod.yml up -d --build`，通过 `curl https://<domain>/api/actuator/health` 验证 `UP` 状态即可对外提供 H5 与小程序服务。

---

## 6. 横切机制与非功能质量设计

### 6.1 鉴权与实时数据范围控制

1. **认证链路（Spring Security + OAuth2 Resource Server）**：
   - 学生端（微信小程序）：调用 `uni.login()` 获取临时 `code` -> 后端 `POST /api/auth/wechat-login` 调用微信 `jscode2session` 换取 `openid` -> 创建或查询 `account` -> `NimbusJwtEncoder` 签发有效期 7 天的 JWT，并在同一事务内写入 `user_session`。
   - H5 测试登录仅在 H5 开发构建中可用。生产 H5 和小程序在构建时剔除该入口。后端仅在 `dev` profile 且 `foodview.dev-login.enabled=true` 时注册 `DevAuthController`。生产环境请求 `POST /api/auth/dev-login` 返回 404。
   - 内部账号（档口员工、食堂管理员、校方管理员、平台运营）：由平台运营发起创建。`CreateInternalAccountDTO` 先对用户名执行 `trim()`，再校验长度。查重和入库使用同一值。系统生成随机初始密码，创建成功时仅向该运营展示一次，密码经 `BCryptPasswordEncoder` 加盐哈希；`must_change_password = true` 时仅放行 `GET /api/auth/me` 与 `POST /api/auth/change-password`，已通过角色与参数检查的其他业务请求在常规会话校验时返回 `403/1004`（会话吊销 `401` 优先于首登改密拦截），改密成功后置 `false` 放行。
   - 内部登录通过 `clientType` 记录 H5 或微信小程序来源，仅供审计。运营创建有范围的账号时，`AdminAccountService` 在事务内调用 `ShopScopeService` 校验食堂存在、档口启用且归属相符。V3 缺表时返回 501，不写入账号。无 V3 时测试仅模拟约定列。验收时另在真实 V3 空库准备合成数据，核对正常绑定、错误归属及停用档口。
   - 改密和部署引导统一校验 8～64 个 UTF-16 代码单元、UTF-8 编码最多 72 字节。改密请求返回时须核对提交时的会话，切换身份后清除两项密码输入，旧响应不更新新账号的页面。
   - 通知标题和内容按 Unicode 码点计数，上限分别为 120 和 500。仅超限时截断并保留三个点的位置，避免拆开补充平面字符。
   - **JWT 载荷极简原则**：仅携带 `sub`（`accountId`）、`role`、`jti`、`iat` 与 `exp` 五项声明，**严禁将 `openid`、`bound_canteen_id`、`bound_stall_id` 或账号启用状态写入 Token**。
2. **双层授权防越权**：
   - 第一层检查身份与角色。`SecurityConfig` 对公开入口显式放行，对 `/admin/accounts`、`/admin/accounts/**` 和 `/ops/**` 前置要求 `OPERATOR`。非运营登录后提交非法建号请求也先返回 `403/403`。账号管理控制器另设 `@PreAuthorize`。
   - 第二层（数据范围细粒度）：所有涉及本档口或本食堂的写/查接口在 Service 入口调用 P1 `DataScopeChecker.assertStallAccess(accountId, jti, stallId, canteenId)` 或 `assertCanteenAccess(accountId, jti, canteenId)`，每次实时查询 `account` 表的 `status` 与绑定关系——若账号已被停用或归属已调岗，立即返回 HTTP `403`（`NFR-506`）。

### 6.2 统一异常处理与响应信封

- **Controller 层异常**由 `GlobalExceptionHandler` 转为 `{ "code": <int>, "message": "<string>", "data": null }`。HTTP 状态取自 `ErrorCode.httpStatus()`，响应体业务码取自 `ErrorCode.code()`。
  - `BizException` -> 返回对应 `ErrorCode` 的业务码与语义化 HTTP 状态码（如 V3 缺表导致绑定不可用时返回 `501/501`，微信换码失败返回 `502/1001`）。
  - `MethodArgumentNotValidException` / `ConstraintViolationException` -> HTTP `400` + `ErrorCode.INVALID_PARAM`。
  - `NoResourceFoundException`（未匹配路由与未暴露 Actuator 路径）-> 独立映射为 HTTP `404`（防止落入兜底分支返回 `500`）。
  - 未知异常 -> HTTP `500` + `ErrorCode.INTERNAL_ERROR`，服务端记录完整堆栈，客户端仅返回脱敏提示。
- **过滤器链异常**：Spring Security 的认证失败（401）与鉴权拒绝（403）在进入 DispatcherServlet 前抛出，无法被 `@RestControllerAdvice` 捕获。因此在 `SecurityFilterChain` 中注册自定义 `JsonAuthenticationEntryPoint`（HTTP `401`, `code=401`）与 `JsonAccessDeniedHandler`（HTTP `403`, `code=403`），使业务接口的认证和权限错误也使用统一信封。Actuator 健康检查保留自身响应格式。前端仅在 HTTP 2xx 且 `code=0` 时接受成功结果。原密码错误（`401/1002`）和权限拒绝（`403`）保留当前会话，旧请求的失效响应不能清除新会话。

### 6.3 数据一致性与并发控制

| 风险场景 | 一致性保障手段 | 失败/冲突表现 |
| --- | --- | --- |
| 同日重复提交五维评价、重复投想尝票/建议票、重复举报 | 数据库唯一索引（`UK`）兜底 + Service 层前置判重 | 捕获 `DuplicateKeyException` 转译为对应业务 `409` 错误码，不暴露底层 SQL 异常。 |
| 两名员工/管理员并发受理或修改同一问题条目 | `feedback_ticket.version` 乐观锁 + 条件更新 `WHERE id=? AND status=? AND version=?` | 受影响行数为 0 时抛出 `409`（`TICKET_CONFLICT`），提示刷新最新状态。 |
| 评价带问题建单、改价写历史、试供改档口状态、运营合并菜品档案 | 单库 Spring `@Transactional(rollbackFor = Exception.class)` 本地 ACID 事务 | 任一步失败全部回滚，严禁出现“改了价没留历史”或“试供创建但档口状态未切换”的半成品状态。 |
| 学生删除带关联问题条目的评价 | 按 `UC-202b` 分情况处理：未进入处理流程（`PENDING`）的条目同步清理；已受理、处理中、已回复、已拒绝或已关闭的条目（`ACCEPTED / PROCESSING / REPLIED / REJECTED / CLOSED`）逻辑删除评价（`visibility_status='DELETED_BY_USER'`），同事务将 `feedback_ticket.review_id` 置 `NULL` | 既清理无意义的待办，又保留档口/食堂/校方已有的处理、拒绝与督办历史，避免原评价继续公开展示（`FR-213 / UC-202b`）。 |
| 定时扫描到期试供/限时供应/7 天自动关闭 | 幂等条件更新（如 `WHERE status='IN_PROGRESS' AND end_at <= NOW()`） | 即使定时任务重入或重启重复执行，也不会重复下架或重复写入多条日志。 |

### 6.4 安全性与隐私脱敏（`NFR-506`）

- **角色字段级脱敏（DTO/VO 物理隔离）**：
  - 评价公开 VO 仅输出 `authorNickname`，严禁输出 `studentId`、`wechatOpenid` 或真实身份字段。
  - 问题条目对外 VO（访客与其他学生）不可见 `replyContent`、`rejectReason` 与 `ticket_log`；学生本人仅可见 `public_note`、`reply_content`、`reject_reason`；`internal_remark` 仅在内部管理端 VO 出现；举报与审核记录对学生和访客完全不可见。
- **输入校验与防注入**：所有请求体启用 Jakarta Validation（长度、枚举、`1~5` 评分范围、时间先后）；MyBatis-Plus 与 XML SQL 严禁使用 `${}` 拼接用户输入，统一使用 `#{}` 参数绑定防 SQL 注入；文本评价输出至 H5 时依靠 Vue 默认模板转义防 XSS，严禁使用 `v-html` 渲染用户内容。
- **攻击面收敛**：Actuator 仅暴露 `health` 端点（`/api/actuator/health`），禁用 `env`、`beans`、`heapdump` 等敏感端点；当前未接入 Swagger UI。生产 H5 构建剔除测试登录入口。

### 6.5 可维护性与质量门禁

- **文档与代码同源演进**：每个业务模块 PR 必须附带对应需求编号（`FR/UC`）与 JUnit 5 单元测试（优先覆盖状态机非法流转、48h/72h 超时边界、越权 403 与并发锁冲突）。
- **自动化 CI 双门禁**：GitHub Actions（`.github/workflows/ci.yml`）强制校验后端 `./mvnw -B verify` 与前端 `pnpm install --frozen-lockfile && pnpm type-check && pnpm build:h5 && pnpm build:mp-weixin`，两项全绿且通过人工评审后方可以 Merge Commit 合入 `main`。
- **可逆演进锚点**：通知写入收口在 `NotificationService`、文件存储预留 `ObjectStorageService`、到期调度逻辑封装在独立 Scheduler Bean 中，确保后续按 `ADR-001` 接入 RabbitMQ / Redis / OSS 时仅替换基础设施适配实现，不改动核心领域逻辑。

---

## 7. 核心构件详细设计

本章依据概要设计的模块边界，对系统最核心、业务规则最复杂的 **3 个关键构件** 给出构件级详细设计。设计粒度严格控制在**职责定位、对外契约（输入/输出/异常）、状态迁移真值表、核心算法思路与并发不变量**层面，使负责对应模块的开发者拿到文档即可直接开工，同时不在设计文档中越界编写循环变量、异常捕获等编码实现细节。

![食见 FoodView 核心构件详细设计与契约边界图](assets/sds/detailed-component-design.png)

### 7.1 构件一：结构化反馈闭环与超时督办引擎（`feedback/` · P3 负责）

> **一句话职责**：管理学生五维评价的同日唯一写入与评分聚合，驱动问题条目不可逆六态闭环、48h/72h 严格超时督办以及内容举报审核，并保证跨角色字段级脱敏隔离。

#### 7.1.1 构件接口与输入输出契约

| Service 方法契约 | 调用方 | 核心输入 | 预期输出 | 关键不变量与失败错误码 |
| --- | --- | --- | --- | --- |
| `ReviewService.createReview(studentId, cmd)` | `ReviewController` | `stallDishId`、五维星级（各 `1..5`）、`content`、可选 `problemTypes[]` | `reviewId`、关联 `ticketId`（可空）、最新五维均分摘要 | 先调 P2 校验 `stall_dish` 在架（下架/不存在返回 `404`）；同学生同档口菜品同日仅允许 1 条（`UK` 冲突转译 `409`）；勾选问题类型时必须在同一事务内建单并写首条 `ticket_log` |
| `ReviewService.deleteReview(studentId, reviewId)` | `ReviewController` | `studentId`、`reviewId` | 删除结果摘要 | 仅作者本人可删（非作者 `403`）；按 `UC-202b` 分流：关联工单仍为 `PENDING`（未进入处理流程）时同步清理待办，已进入 `ACCEPTED / PROCESSING / REPLIED / REJECTED / CLOSED` 时将评价置 `DELETED_BY_USER` 并将 `feedback_ticket.review_id` 置 `NULL` 保留问题条目与处理轨迹 |
| `ReviewService.getRatingSummary(dishArchiveId / stallDishId)` | P2 / P4 / P5 | 菜品档案 ID 或档口菜品 ID | 五维均分、有效评价数 | 仅统计 `visibility_status = 'VISIBLE'` 的评价；对外提供唯一聚合口径，防止各域自写 SQL 造成统计偏差 |
| `TicketWorkflowService.transit(operatorId, ticketId, action, payload)` | `TicketController` | 操作人、`ticketId`、动作（`ACCEPT`/`PROCESS`/`REPLY`/`REJECT`/`CLOSE`，分别对应 `/accept` `/process` `/reply` `/reject` `/close`）、`version`、说明文本 | 更新后的工单 VO 与新 `version` | 前置经 P1 `DataScopeChecker` 校验归属与启用态；严格遵守六态迁移真值表与乐观锁 `version`；写入 `ticket_log` 并在回复/拒绝后调用 P1 `NotificationService.notify(...)` |
| `TicketSupervisionService.supervise(schoolAdminId, ticketId, note)` | `TicketController` | 校方管理员 ID、`ticketId`、督办意见 | 督办记录 ID、`overdueStage` | 仅 `SCHOOL_ADMIN` 可调用；校验目标工单当前处于 48h 或 72h 超时态（未超时返回 `409 / 3006`）；仅追加 `ticket_supervision`、置 `is_escalated = 1` 并通知对应食堂管理员，**严禁修改 `status` 或 `reply_content`** |
| `ReportModerationService.auditReport(operatorId, reportId, decision, reason)` | `ReportController` | 运营 ID、`reportId`、`APPROVED_HIDE`/`REJECTED`、审核理由 | 审核结果 | 仅 `OPERATOR` 可调用；审核通过时同事务将对应 `review.visibility_status` 置 `HIDDEN_BY_REPORT`，并通知举报人/记录审计轨迹 |

#### 7.1.2 问题条目六态迁移真值表（不可逆状态机）

| 当前状态 | 允许动作 | 合法目标状态 | 操作人权限与数据范围约束 | 前置/后置不变量 |
| --- | --- | --- | --- | --- |
| `PENDING` | 受理（`ACCEPT`） | `ACCEPTED` | 本档口 `STALL_STAFF` 或本食堂 `CANTEEN_ADMIN` | 乐观锁写入 `handler_id = operatorId`、`accepted_at = NOW()`；并发抢单失败方返回 `409` |
| `PENDING` | 拒绝（`REJECT`） | `REJECTED` | **仅本食堂 `CANTEEN_ADMIN`**（档口员工返回 `403`） | 必填学生可见 `reject_reason`；写 `ticket_log` 并站内通知学生 |
| `ACCEPTED` | 开始处理（`PROCESS`） | `PROCESSING` | **仅原受理人**（`operatorId == handler_id`，否则 `403`） | 对应 `POST /api/feedback-tickets/{id}/process`；不重置 72h 回复超时基准时间（仍以 `accepted_at` 计） |
| `ACCEPTED` | 拒绝（`REJECT`） | `REJECTED` | **仅本食堂 `CANTEEN_ADMIN`**（不受原 `handler_id` 锁定限制） | 满足 `FR-215` 拒绝例外；必填 `reject_reason` 并站内通知学生 |
| `PROCESSING` | 拒绝（`REJECT`） | **禁止** | — | 已进入实质处理不可再拒绝，返回 `409` |
| `PROCESSING` | 回复（`REPLY`） | `REPLIED` | **仅原受理人**（`operatorId == handler_id`） | 不允许从 `ACCEPTED` 跳过 `PROCESSING` 直接回复；必填非空 `reply_content`；记录 `first_replied_at` 并站内通知学生 |
| `REPLIED` | 确认关闭（`CLOSE`） | `CLOSED` | 原评价作者（`author_id`） | 记录 `closed_at`；终态不可逆 |
| `REPLIED` | 定时自动关闭 | `CLOSED` | 系统定时任务（`@Scheduled`） | 满足 `first_replied_at <= NOW() - 7 DAY` 幂等更新为 `CLOSED` |

#### 7.1.3 关键算法思路与并发/边界策略

1. **并发受理锁定（乐观锁裁决）**：两名档口员工或食堂管理员同时点击同一 `PENDING` 条目受理时，不采用长事务悲观锁阻塞读路径，而是由条件更新 `WHERE id = ? AND status = 'PENDING' AND version = ?` 结合 `version = version + 1` 原子裁决；返回影响行数为 `0` 时直接转译为业务冲突（HTTP `409`），提示刷新页面。
2. **48h / 72h 严格超时判定（`NFR-503` 唯一口径）**：
   - 受理超时：`status = 'PENDING'` 且 `submitted_at < NOW() - 48h`（严格大于 48 自然小时，恰好满 `48:00:00` 不算超时）。
   - 处理超时：`status IN ('ACCEPTED', 'PROCESSING')` 且 `accepted_at < NOW() - 72h`（进入 `PROCESSING` 不重置计时，恰好满 `72:00:00` 不算超时）。
   - 超时标记作为只读派生属性与看板/督办统一判定依据，**不篡改工单主状态**；P5 看板与 P1 超时通知均复用此单一判定方法。
3. **角色字段级脱敏投影策略（`NFR-506`）**：为杜绝接口误漏字段，按视图角色物理拆分三套 VO：
   - `PublicReviewVO`（访客/所有学生）：仅含作者 `nickname`、五维评分、公开正文与 `isEdited`，严禁包含 `studentId`、`wechatOpenid`、回复内容或拒绝理由。
   - `AuthorTicketVO`（仅作者本人）：展示工单状态、处理人角色标签、`public_note`、`reply_content`、`reject_reason`，隐藏 `internal_remark` 与所有举报/审核记录。
   - `InternalTicketVO`（授权内部人员）：经 `DataScopeChecker` 放行后完整返回处理轨迹、超时标签、督办记录与 `internal_remark`。

---

### 7.2 构件二：档口菜品供餐状态机与试供转正协作引擎（`dish/` & `cocreation/` · P2 & P4 协作）

> **一句话职责**：P2 独占 `stall_dish` 供餐状态与价格变更的唯一写入口并负责跨食堂搜菜与争议档案合并；P4 通过 P2 显式 Service 契约驱动试供全生命周期、投票与排名计算，确保档口级隔离与菜品档案级去重聚合。

#### 7.2.1 构件接口与跨模块契约

| 拥有方与方法契约 | 调用方 | 核心输入 | 预期输出 | 关键不变量与失败错误码 |
| --- | --- | --- | --- | --- |
| `P2 DishSupplyService.updateSupplyAndPrice(operatorId, stallDishId, cmd)` | `DishController` | 目标供应状态、可选限时起止时间、可选新价格（分） | 更新后的档口菜品 VO | 前置 `DataScopeChecker` 校验本档口/本食堂权限；限时状态必须满足 `limitedStartAt < limitedEndAt`（否则 `400`）；改价同事务写入 `price_history` 并刷新所属 `canteen` 价格区间 |
| `P2 DishSupplyService.startTrialSupply(stallDishId, startAt, endAt)` | **P4 `TrialService`** | `stallDishId`、试供起止时间 | 更新后的供餐状态 | 仅切换**该档口**记录为 `LISTED + TRIAL_LIMITED`，不波及其他档口同名菜品；若该档口当前已处于 `TRIAL_LIMITED` 则拒绝并返回 `409` |
| `P2 DishSupplyService.finishTrialOffShelf(stallDishId)` | **P4 到期定时任务** | `stallDishId` | 下架结果 | 幂等仅将**该档口**置为 `OFF_SHELF`，不影响 `dish_archive` 历史评分与其他档口供应 |
| `P2 DishSupplyService.promoteTrialToRegular(stallDishId)` | **P4 `TrialService`** | `stallDishId` | 恢复常规在售 VO | 将该档口从试供下架态恢复为 `LISTED + AVAILABLE` 并清空限时窗 |
| `P2 DishMergeService.mergeArchives(operatorId, targetId, sourceIds)` | `OpsDishController` | 保留档案 ID、待合并源档案 ID 列表 | 合并结果摘要 | 仅 `OPERATOR` 可调用；单事务内将源档案置 `MERGED`、重挂 `stall_dish`（同档口冲突前置拦截返回 `409`）、去重归并 `want_vote`（同学生同档案仅留 1 票），评价/变价历史/试供记录保留原档口归属 |
| `P4 TrialCoCreationService.createTrial(adminId, cmd)` | `TrialController` | `stallDishId`、`startAt`、`endAt`、`description` | `trialId`、状态 `IN_PROGRESS` | 校验本食堂权限；按精确时间戳校验 `24h <= (endAt - startAt) <= 336h`（`1~14天`），否则 `400`；校验该 `stallDishId` 无进行中试供；同事务写 `trial_supply` 并调 P2 `startTrialSupply` |

#### 7.2.2 档口菜品正交状态矩阵与试供联动规则

| `listing_status` | `supply_status` | 搜索列表可见性（`FR-101`） | 详情直访行为（`FR-102`） | 允许触发事件与下一状态 |
| --- | --- | --- | --- | --- |
| `LISTED` | `AVAILABLE` | 可见（排在售罄之前） | 正常返回详情与评价 | 员工置售罄 -> `SOLD_OUT`；设常规限时 -> `REGULAR_LIMITED`；管理员下架 -> `OFF_SHELF` |
| `LISTED` | `REGULAR_LIMITED` | 可见（与在售同组，标限时标签） | 正常返回并展示限时窗 | 提前结束 -> `AVAILABLE`；`@Scheduled` 扫表到期 -> `SOLD_OUT`；管理员下架 -> `OFF_SHELF` |
| `LISTED` | `SOLD_OUT` | 可见（**排在在售/限时之后**） | 正常返回并提示已售罄 | 员工补货恢复 -> `AVAILABLE`；设限时 -> `REGULAR_LIMITED`；管理员下架 -> `OFF_SHELF` |
| `LISTED` | `TRIAL_LIMITED` | 可见（标试供标签） | 展示试供周期与定向反馈入口 | P4 到期扫表调 P2 `finishTrialOffShelf` -> `OFF_SHELF`（并置 `trial_supply = ENDED`） |
| `OFF_SHELF` | `OFF_SHELF` | **不可见（强制过滤）** | **返回 HTTP `404`**（历史评价仍计入 `dish_archive` 公开评分） | 管理员常规上架 -> `LISTED + AVAILABLE`；试供确认转正 -> `LISTED + AVAILABLE` |

#### 7.2.3 关键算法思路

1. **跨食堂按菜名搜索与排序算法（`FR-101`）**：
   - 先过滤 `dish_archive.status = 'ACTIVE'` 且 `stall_dish.listing_status = 'LISTED'`，按关键词匹配菜名并叠加食堂/品类/价格带筛选条件。
   - 排序优先级：第一键为供应可用度桶（`AVAILABLE` / `REGULAR_LIMITED` / `TRIAL_LIMITED` 桶值 `0`，`SOLD_OUT` 桶值 `1`），确保售罄菜品稳定排在在售后方；第二键按用户指定排序（五维均分降序、价格升序或默认关联度），并批量组装 P3 提供的五维评分摘要，避免 N+1 查询。
2. **共创排名与防重算法（`FR-321 / FR-324`）**：
   - `tab = TRIAL_ENDED`（已结束试供榜）：筛选 `trial_supply.status IN ('ENDED', 'PROMOTED')`，以 `dish_archive_id` 聚合去重想尝票总数作为第一排序键（降序），同票时以该档案所有纳入排名的已结束试供的 `trial_feedback` 五维综合均分作为第二排序键（降序），再按试供结束时间倒序打破平局。
   - `tab = REGULAR_WANT`（常规想尝榜）：按 `dish_archive` 级想尝票数降序排列，严格避免跨档口重复累加同一档案票数（与 P5 看板口径一致）。
3. **试供与常规限时到期定时扫描（幂等设计）**：定时任务每 5 分钟分批拉取到期记录，对每条记录以条件更新锁定状态（如 `status = 'IN_PROGRESS' AND end_at <= NOW()`）后再在同一事务内回调 P2 下架，保证任务重试或进程重启不会重复下架或误伤后续新发起的试供。

---

### 7.3 构件三：JWT 认证与实时数据范围鉴权引擎（`account/` & `common/` · P1 负责）

> **一句话职责**：统一承接微信与内部账号认证、JWT 签发、验签与数据库会话校验、过滤器链异常信封化、实时查库防越权（`DataScopeChecker`）以及全站站内通知写入收口。

#### 7.3.1 认证、鉴权与异常信封协同逻辑

1. **双通道登录与失败降级**：
   - 微信登录时，用户取消授权或小程序未取得 code，当前登录流程回到访客态，不发送换码请求。取得 code 后调用 `POST /api/auth/wechat-login`。服务端换码失败返回 `502/1001`，成功则按 `wechat_openid` 查找或创建学生账号并签发 JWT（见 §6.1）。切换身份后忽略旧回调。
   - 内部账号登录（`POST /api/auth/internal-login`）：校验 `username`、`BCrypt` 密码哈希及 `status = 'ACTIVE'`；停用账号直接拒绝登录（`403`）。
   - H5 测试登录适用 §6.1 的构建与注册条件。
2. **`DataScopeChecker` 实时防越权算法（核心安全不变量）**：
   - 鉴于 JWT 有效期为 7 天且不做 refresh，若将 `bound_stall_id / bound_canteen_id` 或账号启用状态缓存进 Token，一旦运营停用账号或调岗，原 Token 将在剩余有效期内持续越权。
   - 因此所有受保护的档口/食堂/运营接口在 Controller `@PreAuthorize` 角色粗检通过后，必须在 Service 入口调用 `DataScopeChecker` 实时查 `account` 表：
     1. 使用账号 ID 和 `jti` 核对当前会话。账号停用返回 `403/1003`，账号或会话不存在、会话吊销、会话到期返回 `401/401`，未完成首登改密返回 `403/1004`（例外见 §6）。
     2. 若角色为 `STALL_STAFF`，强制要求 `account.bound_stall_id == targetStallId`。
     3. 若角色为 `CANTEEN_ADMIN`，强制要求 `account.bound_canteen_id == targetCanteenId`（或目标档口所属食堂 ID 匹配）。
     4. 若角色为 `SCHOOL_ADMIN`，仅放行全校只读查询与超时督办接口，拒绝任何档口改价/上下架/反馈回复写入。
3. **`ErrorCode` 双字段拆分与统一信封兜底**：
   - `ErrorCode` 用 `httpStatus` 表示协议状态，用 `code` 区分通用错误和领域错误。例如微信换码失败对应 HTTP 502 和业务码 1001。成功响应由 `ApiResponse.ok` 设置业务码 0。
   - 在 `SecurityFilterChain` 注册 `JsonAuthenticationEntryPoint`（`401`）与 `JsonAccessDeniedHandler`（`403`），覆盖过滤器链抛出但无法进入 `@RestControllerAdvice` 的认证/鉴权异常。

---

## 8. 设计评审单与签字记录

本节作为概要设计与详细设计联合评审的正式留痕记录。每次评审须对照以下四维检查清单逐项核验，全部阻断项清零并经评审人签字确认后方可进入对应编码迭代。

### 8.1 设计评审检查清单

| 评审维度 | 检查项编号 | 检查要点 | 当前核验状态 | 对应文档位置 |
| --- | --- | --- | --- | --- |
| **一、设计深度与职责边界** | `REV-01` | 每个核心构件职责能否一句话讲清，是否与 `docs/PLAN.md` 模块所有权一致 | 已核验通过 | §3.2、§7.1 ~ §7.3 |
| **一、设计深度与职责边界** | `REV-02` | 详细设计粒度是否合适（写代码的人能照着做，且未越界写具体循环/捕获代码） | 已核验通过 | §7.1 ~ §7.3 |
| **一、设计深度与职责边界** | `REV-03` | 跨模块写操作是否全部收敛于拥有方 Service 契约（禁止跨模块直写他域表） | 已核验通过 | §3.2、§7.2.1 |
| **二、数据模型与一致性** | `REV-04` | 19 张表命名、主键、`price_cents` 整型分、唯一约束与 `SRS` 领域模型是否完全一致 | 已核验通过 | §4.1、§4.2 |
| **二、数据模型与一致性** | `REV-05` | 并发受理乐观锁、48h/72h 严格不等式超时、删评解绑（`UC-202b`）与改价原子事务是否闭环 | 已核验通过 | §6.3、§7.1.2、§7.1.3 |
| **三、接口、安全与可追溯性** | `REV-06` | `API-Contract.md` 55 个接口与 `SRS` 24 条 P0 / 3 条 P1 需求、错误码分段是否双向对齐 | 已核验通过 | `API-Contract.md`、§6.2 |
| **三、接口、安全与可追溯性** | `REV-07` | 鉴权实时查库防越权（`DataScopeChecker`）、角色字段级 VO 脱敏与 H5 测试登录构建期剔除是否明确 | 已核验通过 | §6.1、§6.4、§7.3 |
| **四、部署拓扑与可测试性** | `REV-08` | UML 部署图是否说清客户端、云服务器、数据库、网络端口、防火墙与外部微信协议 | 已核验通过 | §5、§5.1 |
| **四、部署拓扑与可测试性** | `REV-09` | 关键状态机与边界约束是否已映射到可执行测试用例与里程碑验收标准 | 已核验通过 | `TEST-PLAN.md`、`MILESTONES.md` |

### 8.2 正式评审与签字记录表

| 评审轮次 | 评审日期 | 评审范围 | 评审参与人（角色） | 发现问题与整改闭环记录 | 评审结论 | 签字确认 |
| --- | --- | --- | --- | --- | --- | --- |
| 第 1 轮（概要设计） | `2026-12-18` | 体系结构、ADR-001、19 表 ER、API 契约（PR #13） | 架构设计 / 开发成员 | 1. 已于 `2026-12-25` 统一 `reject` 仅限 `CANTEEN_ADMIN`、`reply` 仅从 `PROCESSING`、`48h/72h` 严格小于口径、`ErrorCode` 双字段拆分及补齐漏列接口 | **通过（已闭环修订）** | 已在 PR #13 及本地一致性修订中确认 |
| 第 2 轮（详细设计与部署） | `2026-12-25` | §5 UML 部署图、§7 三大核心构件详细设计、与 `MILESTONES.md` / `TEST-PLAN.md` 对齐 | 全体组员（P1~P5） / 课程指导教师 | 待课堂评审及组内交叉复核后补充具体意见与整改 PR 编号 | **待课堂/组内评审签字** | 组长：`____` / 评审人：`____` / 教师：`____` |
