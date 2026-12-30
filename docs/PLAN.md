# 食见分工方案

五人小队各自负责什么、模块之间靠哪些接口对接、哪些文件只能一个人改。需求以 [SRS.md](SRS.md) 为准，工程约定见 [../CONVENTION.md](../CONVENTION.md)。

下文用 P1 到 P5 指代成员，与 SRS 里 P0、P1 的需求优先级无关。

## 前提

- 主线已合入 [#24](https://github.com/tju-se-design/foodview/pull/24)，包含账号、会话、通知、鉴权及 V2 迁移。[#32](https://github.com/tju-se-design/foodview/pull/32) 已合入食堂、档口和菜品目录及 V3 迁移。
- 需求已基线化：SRS v1.0，`models/` 下 27 个 puml 模型（用例图、领域类图、状态图、顺序图）。
- 鉴权已定为 Spring Security + JWT，见约定文件第 8 节。
- 本文件不排期，只说明依赖关系：谁必须先交付，谁可以并行。

## 切分原则

一人负责一个 SRS 业务模块，后端 domain 包、前端页面和 `src/api/` 里的请求函数由同一人写。

仓库约定要求后端按 domain 分包，每个 domain 自带 controller/service/mapper/entity/dto，而 SRS 正好按 3.1.1 到 3.1.6 分模块，边界是现成的。审核类动作也归到被处理的对象所在域：举报评价进反馈域，审核新品建议进共创域，合并重复菜品档案进菜品域。运营侧要看一个统一待审队列，由数据侧加只读查询解决，两域不共享可写表。

前后端横切的问题是前端全程等接口，后端五个人抢同一个 `ApiResponse` 和 `ErrorCode`，小程序的双端差异压在一个人身上。

## 分工

| 成员 | 负责模块 | 后端包 | 前端目录 | 对外提供 |
| --- | --- | --- | --- | --- |
| P1 | 3.1.6 账号与权限（FR-611 至 613）加公共层 | `common/`、`account/` | `src/request/`、`src/stores/` | 过滤器链、权限与数据范围校验、站内通知、`ErrorCode` 通用段 |
| P2 | 3.1.1 菜品数字档案、3.1.5 访客参考、FR-614 菜品合并 | `dish/`、`shop/` | `pages/dish/`、`pages/stall/`、`pages/visitor/` | 档口供应状态机的唯一写入口，菜品与档口的只读查询 |
| P3 | 3.1.2 结构化反馈，含举报与评价下架 | `feedback/` | `pages/feedback/` | 五维评分聚合、问题条目状态机、超时判定、试供反馈写入 |
| P4 | 3.1.3 菜单共创，含新品建议审核 | `cocreation/` | `pages/co-creation/` | 投票、试供、排名、转正 |
| P5 | 3.1.4 食堂与校方数据 | `analytics/` | `pages/dashboard/`、`components/`、`pages.json` | 聚合看板、价格历史、CSV 导出、演示数据与压测脚本 |

P3 的用例最多：8 个 P0 用例，含问题条目的六状态机（待受理/已受理/处理中/已回复/已关闭/已拒绝）和 NFR-503 的 48/72 小时超时口径。

## 鉴权底座（P1）

后端使用 `spring-boot-starter-security` 和 `spring-boot-starter-security-oauth2-resource-server`，由 `NimbusJwtEncoder` 签发令牌，资源服务器负责签名和时效校验。

P1 的交付清单：

- `SecurityFilterChain`：无状态，关 CSRF 与 formLogin/httpBasic；业务公开面按 FR-512 限定，登录入口、`/ping` 和健康检查允许匿名访问，未暴露的 Actuator 路径返回 404。
- `JwtService`：签发 `sub=accountId`、`role`、`jti`、`iat`、`exp`，有效期 7 天。密钥读环境变量，本地开发值标注 local-only，生产由环境提供。
- 认证失败和鉴权失败各配一个处理器，输出 `{code, message, data}` 信封。这两类异常发生在过滤器链里，`@RestControllerAdvice` 接不到，不配处理器前端只能拿到空 body。
- 数据范围不写入 JWT。受保护请求用账号 ID 和 `jti` 核对会话归属、到期时间与吊销状态，并实时核对账号状态及档口、食堂绑定。
- 系统为新建内部账号生成初始密码，创建成功时仅展示一次，使用 `BCryptPasswordEncoder` 保存摘要；小程序登录走 `uni.login` → `jscode2session` → openid → 建账号 → 签 token。
- H5 测试登录遵循 UC-601 备选流 2c。前端同时使用 `#ifdef H5` 和 `import.meta.env.DEV` 限制入口，后端要求 `dev` 环境及显式开关。生产包检查见 [CI](../.github/workflows/ci.yml)。
- `src/request/index.ts` 统一加 `Authorization: Bearer`，token 存 `uni.setStorageSync`，当前会话失效时回访客态。原密码错误 `401/1002` 和 `403` 保留会话，旧回调不得覆盖新身份。

## 跨模块契约

| 契约 | 拥有者 | 使用方 | 规则 |
| --- | --- | --- | --- |
| 账号范围绑定 | P2 食堂与档口域 | P1 创建内部账号 | 通过 `ShopScopeService.requireBinding` 校验存在性及归属。建号时检查食堂是否存在、档口是否启用并属于该食堂。集成测试使用 V3 迁移建表和合成数据 |
| 档口供应状态迁移 | P2 | P4 的试供发起与到期下架 | 只调方法，不改状态字段，否则 `stall-supply-state.puml` 一张状态图两处实现 |
| 五维评分聚合 | P3 | P2 详情页、P4 排名、P5 看板 | 一份 SQL；档案票数不按档口重复累加（FR-431） |
| 超时判定 | P3 | P5 看板高亮、P1 站内通知 | NFR-503 的 48h/72h 只有一处实现 |
| 权限与数据范围 | P1 | 所有写接口 | `@PreAuthorize` 加一个 `DataScopeChecker`，各域不自写 `if` 判断归属 |
| 站内通知 | P1 | P3 回复提醒、P4 结果通知 | 调 `notify(...)`，不各自建通知表 |

### 试供反馈与排名（待讨论）

当前分工表将试供反馈写入列在 P3 名下，[接口契约](API-Contract.md) 则把 `POST /api/trials/{id}/feedbacks` 列在菜单共创域。结合[详细设计](Software-Design-Specification.md)，建议由 P4 处理试供定向反馈，P3 继续处理普通评价。具体归属待相关成员确认。

- 普通评价使用 `review`。已结束试供榜按想尝票数排序，同票时依 FR-324 按菜品档案汇总所有符合排名条件的已结束试供，以 `trial_feedback` 五维均分比较，不混入普通评价。档口供应状态仍通过 P2 的接口变更。
- **FR-431 核对示例**：同一菜品档案关联两个档口，档案共有 7 张想尝票。看板同时选中两个档口时应显示 7 票，不能累加为 14 票。

## 依赖顺序

```
P1 鉴权与公共层 ──┬──> P2 菜品档案与访客参考 ──┬──> P3 反馈闭环 ──┐
                  │                            ├──> P4 菜单共创 ──┼──> P5 聚合看板
                  └────────────────────────────┴──────────────────┘
P5 的组件、路由与分包骨架在全程可并行，不阻塞任何人（访客参考归属暂按上表归 P2，若 Issue #16 讨论调整分工则同步修订）
```

没有排期压力，第一批交付不必追求完整功能。先合一个最小纵切（登录加一个受保护的空接口），把过滤器链、信封格式和权限注解的用法固定下来，后面四个人照抄。P1 的过滤器链合入之前，别人的写接口只能开在放行路径上。

## 共享文件与号段

| 文件 | 处置 |
| --- | --- |
| `SecurityConfig`、`src/request/index.ts`、`common/**` | P1 独占 |
| `ErrorCode` | 按号段加常量：1xxx 账号、2xxx 菜品、3xxx 反馈、4xxx 共创、5xxx 数据（新增四位业务码前需先由 P1 拆出独立 HTTP 状态与业务码两字段，避免 `GlobalExceptionHandler` 直接把四位码作为 HTTP 状态返回） |
| `pom.xml` | 依赖只由 P1 加，避免各人钉不同版本 |
| `src/pages.json` | P5 独占，tabBar、分包、主包体积预算都在这里 |
| `db/migration/` | 一人一个脚本：`V2__account.sql`、`V3__dish.sql`、`V4__feedback.sql`、`V5__cocreation.sql`、`V6__analytics.sql`；已合并的脚本不改（C3） |
| `application*.yml` | P1 改，别人的配置项在 PR 里说明，由 P1 落 |

要改别人的包，先开 issue 说明理由，或者让对方多出一个接口。

## 完成标准

一个域算做完，要同时满足：

- SRS 里本域 P0 用例在 H5 和微信开发者工具里都能走通。
- 未登录返回 401、越权返回 403，body 是统一信封。按附录 C 的追踪表逐条打接口验，不只看页面藏没藏入口。
- 新增分支有 JUnit 测试，输入输出是具体值。
- `./mvnw -B verify`、`pnpm type-check`、`node --test "tests/**/*.test.cjs"`、`pnpm build:h5`、`pnpm build:mp-weixin` 全绿。
- 用 Testcontainers 创建独立 MySQL 8.4 空库重放 Flyway 迁移。仅跑集成测试时，在 `backend/` 执行 `./mvnw -B -DskipUTs=true verify`，保留开发数据卷。

## 已定与待定

| 事项 | 状态 |
| --- | --- |
| 鉴权框架 | 已定：Spring Security + JWT |
| token 存放 | 已定：统一用 `uni.setStorageSync`，H5 与小程序一套代码，不碰 DOM |
| 有效期与刷新 | 已定：单个 access token 有效 7 天，不做 refresh |
| 内部账号首登改密 | 表结构先留 `must_change_password` 字段；改密流程待 SRS 2.6 补齐 |
| P1 优先级的需求（FR-103、FR-218、FR-433） | 各归其域，P0 完成后处理 |
| 对象存储 | 未选型，FR-218 依赖它，P3 在选型前不实现上传 |
