# 食见（FoodView）后端 API 契约文档

| 文档属性 | 内容 |
| --- | --- |
| **文档编号** | `FV-API-001` |
| **版本号** | `v1.0` |
| **状态** | 草稿（账号与通知见 §3.1，首评与反馈列表见 §3.4，想尝票、新品建议与试供见 §3.5，验证范围见 §5） |
| **依据基线** | `docs/SRS.md`（`FV-SRS-001 v1.0`）、`docs/Software-Design-Specification.md`（`FV-SDS-001`）、`docs/PLAN.md`、`CONVENTION.md` |
| **关联文档** | [ADR-001 架构决策记录](ADR.md) · [概要设计规约](Software-Design-Specification.md) |

---

## 1. 接口总则与统一约定

### 1.1 接入地址与请求头

- **统一路径前缀**：后端 `server.servlet.context-path` 为 `/api`（端口 `8080`），Controller 类上的路由**不重复写 `/api`**，本文所有路径均以客户端实际调用的完整路径 `/api/...` 给出。
- **双端接入方式**：
  - **H5 端**：前端 `src/request/index.ts` 使用相对路径 `/api`（开发期经 `frontend/vite.config.ts` 代理至 `http://localhost:8080`，生产期经 Nginx 反向代理）。
  - **微信小程序端**：无 Vite 代理，默认读取环境变量 `VITE_API_BASE`（本地缺省 `http://localhost:8080/api`，真机须使用已备案 HTTPS 域名）。
  - **微信小程序 HTTP 方法兼容约定**：微信底层 `wx.request` 不支持 `HTTP PATCH`（仅支持 `OPTIONS/GET/HEAD/POST/PUT/DELETE/TRACE/CONNECT`）。因此双端前端 `src/request/index.ts` 在类型层限制仅允许 `uni.request` 原生支持的方法，账号启停与通知标读等局部状态变更接口在前端统一使用 `POST` 调用，后端同时支持 `POST` 与 `PATCH`（保留 `PATCH` 兼容）。
- **内容协商与鉴权头**：
  - 请求体与响应体默认 `Content-Type: application/json; charset=UTF-8`（CSV 导出除外）。
  - 需登录接口统一携带：`Authorization: Bearer <jwt_token>`。
  - 角色缩写约定：`VISITOR`（访客/匿名）、`STUDENT`（学生）、`STALL_STAFF`（档口员工）、`CANTEEN_ADMIN`（食堂管理员）、`SCHOOL_ADMIN`（校方管理员）、`OPERATOR`（平台运营）。

### 1.2 统一响应信封与分页格式

所有业务接口（含 Spring Security 过滤器链拦截的 401/403 响应）均返回 `ApiResponse<T>` 信封，前端严格依据 `code === 0` 判断成功，**不解析 `message` 文本分支**：

```json
{
  "code": 0,
  "message": "ok",
  "data": {}
}
```

分页查询接口（默认 `page=1`，`size=20`，上限 `size<=100`）统一采用以下 `data` 结构：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "records": [],
    "total": 42,
    "page": 1,
    "size": 20
  }
}
```

### 1.3 字段格式约定

- **时间**：统一时区 `Asia/Shanghai`，字符串格式 `yyyy-MM-dd HH:mm:ss`；日期字段格式 `yyyy-MM-dd`。
- **金额**：统一采用整型“分”（`priceCents`，与数据库 `price_cents` 一致，如 `1500` 表示 `15.00` 元），前端负责格式化展示，避免浮点误差。
- **匿名与脱敏**：公开评价列表仅返回 `authorNickname`，不返回 `studentId` 或 `openid`；`internalRemark` 与举报/审核记录绝不下发给学生或访客端。

### 1.4 HTTP 状态码与业务错误码体系

| HTTP 状态码 | 含义 | 适用场景 |
| --- | --- | --- |
| `200 OK` | 成功 | 常规查询、创建、状态变更（统一信封 `code=0`） |
| `400 Bad Request` | 参数错误 | Bean Validation 校验失败、时间区间非法、枚举值非法 |
| `401 Unauthorized` | 未认证 | 缺少 Token、JWT 过期/已吊销或签名无效（`401`）；登录密码或修改密码时原密码错误（`1002`，不清除既有有效会话） |
| `403 Forbidden` | 无权限 | 角色不匹配（`403`）、账号已停用（`1003`）、首次登录未改密（`1004`）、跨档口/跨食堂数据范围越权（`1006`） |
| `404 Not Found` | 资源不存在 | 路由未匹配、目标食堂/菜品/评价/问题条目不存在 |
| `409 Conflict` | 业务冲突 | 用户名重复（`1005`）、同日重复评价、重复投票/举报、问题条目乐观锁并发冲突、状态机非法流转 |
| `500 Internal Server Error` | 服务异常 | 未预期内部异常（响应脱敏，不返回堆栈） |
| `501 Not Implemented` | 功能暂未启用 | 依赖表尚未就绪（如建号所需的食堂、档口表或审核所需的 `dish_proposal` 表），或预留功能尚未启用（如 `FR-218` 附图上传预签名） |
| `502 Bad Gateway` | 上游外部服务异常 | 微信 `jscode2session` 认证接口失败、超时或上游异常（`1001 WECHAT_LOGIN_FAILED`） |

> **HTTP 状态码与四位业务码映射说明**：P1 已在 `ErrorCode` 中拆出独立的 `httpStatus`（标准三位 HTTP 状态码）与业务 `code`（四位号段）两个字段，`GlobalExceptionHandler#handleBiz` 分别写入 HTTP 响应状态与响应体 `code`，确保协议状态与业务码解耦（衔接 Issue #18）。

**业务错误码分段规划（与 `docs/PLAN.md` 对齐）**：

| 码段 | 所属模块 | 典型错误码与枚举名 | 实现状态 |
| --- | --- | --- | --- |
| `0` | 通用 | `0` 成功 | 已实现（`ApiResponse`） |
| `400 / 404 / 500 / 501` | `common/` | `INVALID_PARAM(400)`、`NOT_FOUND(404)`、`INTERNAL_ERROR(500)`、`NOT_IMPLEMENTED(501)` | 已实现（`ErrorCode.java`） |
| `401 / 403 / 409` | `common/` | `UNAUTHORIZED(401)`、`FORBIDDEN(403)`、`CONFLICT(409)` | 已实现（`ErrorCode.java`） |
| `1001 ~ 1999` | `account/`（P1） | `1001 WECHAT_LOGIN_FAILED`（502）、`1002 INVALID_CREDENTIALS`（401）、`1003 ACCOUNT_DISABLED`（403）、`1004 MUST_CHANGE_PASSWORD`（403）、`1005 USERNAME_ALREADY_EXISTS`（409）、`1006 DATA_SCOPE_FORBIDDEN`（403） | 已实现（`ErrorCode.java`） |
| `2001 ~ 2999` | `dish/` & `shop/`（P2） | `2001 CANTEEN_NOT_FOUND`、`2002 STALL_NOT_FOUND`、`2003 DISH_NOT_FOUND`、`2004 STALL_DISH_DUPLICATE`、`2005 INVALID_SUPPLY_TIME_RANGE`、`2006 ARCHIVE_ALREADY_MERGED` | 待实现 |
| `3001 ~ 3999` | `feedback/`（P3） | `3001 REVIEW_ALREADY_EXISTS_TODAY`、`3002 REVIEW_EDIT_FORBIDDEN`、`3003 TICKET_STATE_INVALID`、`3004 TICKET_CONFLICT`（乐观锁/已被他人受理）、`3005 REJECT_REASON_REQUIRED`、`3006 TICKET_NOT_OVERDUE`、`3007 REPORT_DUPLICATE` | `3001` 已实现，其余待实现 |
| `4001 ~ 4999` | `cocreation/`（P4） | `4001 WANT_VOTE_ALREADY_EXISTS`、`4002 PROPOSAL_NOT_APPROVED`、`4003 TRIAL_DURATION_INVALID`（不足 24 小时或超过 336 小时）、`4004 TRIAL_ALREADY_IN_PROGRESS`、`4005 TRIAL_FEEDBACK_DUPLICATE`、`4006 TRIAL_STATE_INVALID` | `4001 ~ 4006` 已实现 |
| `5001 ~ 5999` | `analytics/`（P5） | `5001 INVALID_TIME_GRANULARITY`、`5002 EXPORT_ROW_LIMIT_EXCEEDED` | 待实现 |

---

## 2. 已实现骨架接口（当前代码现状）

本节列出两个基础设施接口。业务接口及其实现进度见 §3 和 §5.4。

| 方法 | 路径 | 功能 | 鉴权 | 后端类 | 前端调用 | 实测状态 |
| --- | --- | --- | --- | --- | --- | --- |
| `GET` | `/api/ping` | 前后端连通性探活 | 公开（`VISITOR`） | `PingController#ping` | `frontend/src/api/ping.ts` | `MockMvc` 单测通过；本机实服务未启动 |
| `GET` | `/api/actuator/health` | Spring Boot 健康检查（仅暴露 `health`） | 公开（内网/运维探针） | Spring Boot Actuator | 无 | 未实测 |

**`GET /api/ping` 响应示例（`200 OK`）**：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "status": "up"
  }
}
```

---

## 3. 业务模块 API 契约

> §3.5 的想尝票和新品建议审核已实现。前后端接入情况见 §4，验证进度见 §5.4。

### 3.1 账号、认证与站内通知（P1：`account/`，对应 `FR-611 ~ FR-613`，基础功能见 #24）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `POST` | `/api/auth/wechat-login` | 学生微信小程序 `code` 换取 JWT（载荷含 `sub/role/jti/iat/exp`） | `VISITOR` | `{ "code": "0a1b...", "nickname": "食客小王" }` | `1001`（502）, `1003` |
| `POST` | `/api/auth/dev-login` | H5 开发/演示测试登录（仅开发构建/本地 `dev` profile + 显式开关生效，生产包与小程序在构建期彻底剔除，生产端点返 `404`，见 `UC-601` 备选流 2c） | `VISITOR` | `{ "mockAccountKey": "student_demo" }` | `400`, `404`, `1003` |
| `POST` | `/api/auth/internal-login` | 内部账号密码登录（4 类内部角色） | `VISITOR` | `{ "username": "canteen1_admin", "password": "***", "clientType": "H5" }` | `400`, `1002`, `1003` |
| `POST` | `/api/auth/change-password` | 内部账号改密；成功后将 `mustChangePassword` 置为 `false` 放行常规受保护接口；原密码错误返 `401/1002` 且保留当前会话 | 4 类内部角色 | `{ "oldPassword": "***", "newPassword": "***" }` | `1002`, `1003`, `400` |
| `GET` | `/api/auth/me` | 获取当前登录账号信息与绑定范围（首登未改密例外放行） | 已登录用户 | 无 | `401`, `1003` |
| `POST` | `/api/admin/accounts` | 平台运营创建内部账号（不可自注册；系统按 UC-602 生成初始密码） | `OPERATOR` | `{"username":"stall_01","role":"STALL_STAFF","nickname":"档口员工","boundCanteenId":1,"boundStallId":2}` | `400`, `403`, `1005`, `501` |
| `POST` / `PATCH` | `/api/admin/accounts/{id}/status` | 平台运营启用/停用**内部账号**，仅停用时同事务吊销会话（因微信小程序 `wx.request` 不支持 `PATCH`，前端统一调 `POST`，后端保留 `PATCH` 兼容） | `OPERATOR` | `{ "status": "DISABLED" }` | `400`, `403`, `404` |
| `GET` | `/api/notifications` | 查询当前用户站内通知分页与未读数 | 已登录用户 | Query: `isRead`, `page`, `size` | `400`, `401`, `1004` |
| `POST` / `PATCH` | `/api/notifications/{id}/read` | 标记单条站内通知已读（因微信小程序 `wx.request` 不支持 `PATCH`，前端统一调 `POST`，后端保留 `PATCH` 兼容） | 通知接收本人 | 无 | `400`, `401`, `403`, `404`, `1004` |

**鉴权顺序与返回值**

- 三个登录入口无需携带 Token。成功时 `data` 包含 `token`、`expiresAt`、`account`。微信换码要求非空 `code`，可选 `nickname` 最多 64 位。小程序未取得 code 时不请求后端。换码失败返回 `502/1001`。内部登录的用户名或密码错误返回 `401/1002`，凭据正确但账号停用返回 `403/1003`。
- 受保护接口缺少有效 JWT 返回 `401/401`。非运营请求账号管理接口时，过滤器先返回 `403/403`，即使请求体不合法。通过角色与参数校验后，服务层检查账号和会话。账号停用返回 `403/1003`，有效账号的会话缺失、过期或已吊销返回 `401/401`。
- 内部账号首登未改密时，`GET /api/auth/me` 仍返回账号，`POST /api/auth/change-password` 允许改密。其余执行 `DataScopeChecker` 常规会话校验的业务操作返回 `403/1004`。改密成功返回 `200/0`、`data: null`。

**创建及首次登录（UC-602）**

- 用户名先按 Java `String.trim()` 去除首尾空格，再校验非空和 3～64 个 UTF-16 代码单元。昵称必填且最多 64 位。用户名重复返回 `409/1005`。档口员工须传两个绑定 ID，食堂管理员只传食堂 ID，校方管理员和运营均不绑定。ID 必须为正整数。禁止在此创建学生账号。
- `POST /api/admin/accounts` 无需传初始密码。成功返回 `200/0`，`data` 包含常规账号字段和一次性的 `initialPassword`。客户端只展示一次。原页面暂时隐藏时，凭据仅在内存中等待同一会话恢复，切换账号或卸载页面立即丢弃。响应丢失时先核对建号结果，避免盲目重试。不得通过查询接口取回明文。后续登录、查询和启停响应均不包含此字段。首次部署引导运营使用独立环境变量，不经过本接口。
- 食堂不存在、档口停用、档口不存在或不属于指定食堂返回 `400/400`。依赖的 V3 表尚未部署时，涉及绑定的创建请求返回 `501/501`。以上情况不写账号。
- 内部账号改密时，新密码为 8～64 个 UTF-16 代码单元，且 UTF-8 编码不超过 72 字节。格式不符或新旧密码相同返回 `400/400`，不更新密码及首登标志。
- 内部登录的可选字段 `clientType` 为 `H5` 或 `MP_WEIXIN`，缺省为 `H5`，只记入会话审计。
- 启停请求的 `status` 取 `ACTIVE` 或 `DISABLED`。目标不存在返回 `404/404`，操作学生或停用自己返回 `400/400`。成功返回更新后的账号。重新启用不会恢复旧会话。

**通知分页与标读**

- `GET /api/notifications` 默认 `page=1&size=20`，页码最小为 1，页大小限制在 1～100，数值越界时取边界值，类型转换失败返回 `400/400`。可选布尔值 `isRead` 只影响列表和 `total`。返回的 `data` 包含 `records/total/page/size/unreadCount`，未读数统计当前接收人的全部未读通知。
- 每条记录含 `id/ticketId/bizType/title/content/isRead/createdAt`。首次及重复标读均返回 `200/0`、`data: null`，客户端重查未读数。通知不存在返回 `404/404`，属于他人返回 `403/403`。

**典型示例：`POST /api/auth/internal-login`**

请求体

```json
{
  "username": "xueyi_admin",
  "password": "<创建时交付的初始密码>",
  "clientType": "MP_WEIXIN"
}
```

成功响应（HTTP 200）

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "token": "<JWT>",
    "expiresAt": "2026-05-01 12:00:00",
    "account": {
      "id": 12,
      "accountType": "INTERNAL",
      "role": "CANTEEN_ADMIN",
      "username": "xueyi_admin",
      "nickname": "学一食堂管理员",
      "mustChangePassword": true,
      "boundCanteenId": 1,
      "boundStallId": null,
      "status": "ACTIVE"
    }
  }
}
```

### 3.2 访客就餐参考与食堂档口管理（P2：`shop/`，对应 `FR-511 ~ FR-512`、`FR-105`）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/canteens` | 获取全校食堂概况列表（位置、开放时间、价格区间、在架菜数） | `VISITOR`（全部） | 无 | — |
| `GET` | `/api/canteens/{id}` | 获取食堂详情及下属档口与菜品分布 | `VISITOR`（全部） | Path: `id` | `2001` |
| `GET` | `/api/admin/stalls` | 列出本食堂的档口（含已停用），供维护页选择 | `CANTEEN_ADMIN` | Query: `canteenId` | `403`, `1006` |
| `POST` | `/api/admin/stalls` | 食堂管理员在本食堂新增档口 | `CANTEEN_ADMIN` | `{ "canteenId", "name", "floorLocation", "openHours" }` | `403`, `1006`, `409` |
| `PUT` | `/api/admin/stalls/{id}` | 食堂管理员更新本食堂档口信息或启停状态 | `CANTEEN_ADMIN` | `{ "name", "floorLocation", "openHours", "status" }` | `403`, `1006`, `2002` |

### 3.3 菜品数字档案与供应维护（P2：`dish/`，对应 `FR-101 ~ FR-105`、`FR-614`）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/dishes/search` | 按菜名跨食堂搜索，支持价格区间和价格升序（排除下架；售罄始终排在在售、限时之后） | `VISITOR`（全部） | Query: `keyword`, `canteenId`, `category`, `minPriceCents`, `maxPriceCents`, `sort`, `page`, `size` | `400` |
| `GET` | `/api/stall-dishes/{id}` | 查看档口菜品详情（含档口价、供应态、五维均分、想尝票数与公开评价摘要；已下架即使通过旧链接访问也返回 `404`，见 `UC-102` 备选流 1a） | `VISITOR`（全部） | Path: `id` | `404`, `2003` |
| `GET` | `/api/dishes/{archiveId}/compare` | 跨档口对比同一菜品档案的价格、均分与供应态（**P1 `FR-103`**） | `VISITOR`（全部） | Path: `archiveId` | `2003` |
| `GET` | `/api/staff/stalls/{id}/dishes` | 在授权档口内列出可维护菜品（含已下架） | `STALL_STAFF`、`CANTEEN_ADMIN` | Path: `id`（档口 ID） | `403`, `1006`, `2002` |
| `GET` | `/api/admin/dish-archives` | 上架前分页查询有效档案（含尚无在架档口的档案），菜名完全匹配项优先 | `CANTEEN_ADMIN` | Query: `keyword`, `page`, `size` | `400`, `403` |
| `POST` | `/api/admin/stalls/{stallId}/dishes` | 食堂管理员为本食堂档口上架新菜品（绑定或新建 `dish_archive`） | `CANTEEN_ADMIN` | `{ "dishArchiveId", "dishName", "category", "priceCents", "description" }` | `403`, `1006`, `2004` |
| `POST` / `PATCH` | `/api/admin/stall-dishes/{id}/listing` | 食堂管理员上下架本食堂档口菜品 | `CANTEEN_ADMIN` | `{ "listingStatus": "OFF_SHELF" }` | `403`, `1006`, `2003` |
| `POST` / `PATCH` | `/api/staff/stall-dishes/{id}/supply` | 档口员工/食堂管理员更新供应状态（在售/售罄/常规限时） | `STALL_STAFF`、`CANTEEN_ADMIN` | `{ "supplyStatus": "REGULAR_LIMITED", "limitedStartAt", "limitedEndAt" }` | `403`, `1006`, `2005` |
| `POST` / `PATCH` | `/api/staff/stall-dishes/{id}/price` | 档口员工/食堂管理员改价（事务内同步写 `price_history`） | `STALL_STAFF`、`CANTEEN_ADMIN` | `{ "newPriceCents": 1600 }` | `400`, `403`, `1006` |
| `GET` | `/api/ops/dish-archives/duplicates` | 平台运营查看疑似重复菜品档案候选列表及关联档口/票数摘要（`UC-603`） | `OPERATOR` | Query: `page`, `size` | `403` |
| `POST` | `/api/ops/dish-archives/merge` | 平台运营合并重复/争议菜品档案（迁移关联并去重想尝票） | `OPERATOR` | `{ "sourceArchiveId": 108, "targetArchiveId": 12, "reason": "同名重复建档" }` | `403`, `2003`, `2006` |
| `POST` | `/api/ops/dish-archives/duplicates/dismiss` | 平台运营将候选对标记为“非重复”，后续不再提示（`UC-603` 备选流 2a） | `OPERATOR` | `{ "archiveIdA": 108, "archiveIdB": 12 }` | `403`, `2003` |

- 上下架、改价与供应维护：H5 和微信小程序统一发送 `POST`，后端兼容 `PATCH`。普通限时起止按 `yyyy-MM-dd HH:mm:ss` 传递。不存在的日历日期返回 `400`，起止倒挂返回 `400 / 2005`。
- 档口停用后，档口员工和食堂管理员对该档口菜品的新增、上下架、改价和供应状态写入均返回 `403`。管理查询仍可用，食堂管理员可先重新启用档口。
- 搜索的价格上下限均以非负整数分传递，包含边界，可单独传入；上下限倒挂时返回 `400`。排序默认 `RELEVANCE`，`PRICE_ASC` 在同一供应分组内按价格升序。
- 食堂、档口、菜品目录与维护已接入。搜索与详情返回档案级 `avgScores`，无可见评价时为 `null`；详情通过 P3 的公开评价端点分页加载该档口的评价。`wantVoteCount` 待 P4 联调。P3 公开评价查询通过 `DishService.requireListed(stallDishId)` 校验菜品可见性；提交通过 `DishService.requireReviewable(stallDishId, now)` 同时校验供应资格，并取得档案、档口和食堂 ID。
- 食堂详情返回 `{ canteen, stalls, categories, priceBands }`；菜品新上架成功返回档口菜品 ID。

**典型示例：`GET /api/dishes/search?keyword=黄焖鸡&page=1&size=10`**

```json
// Response 200 OK
{
  "code": 0,
  "message": "ok",
  "data": {
    "records": [
      {
        "stallDishId": 201,
        "dishArchiveId": 15,
        "dishName": "黄焖鸡米饭",
        "canteenName": "学苑食堂",
        "stallName": "二楼砂锅窗口",
        "priceCents": 1600,
        "supplyStatus": "AVAILABLE",
        "avgScores": {
          "taste": 4.4,
          "price": 4.1,
          "portion": 4.3,
          "supply": 4.5,
          "hygiene": 4.2
        },
        "wantVoteCount": 87
      },
      {
        "stallDishId": 219,
        "dishArchiveId": 15,
        "dishName": "黄焖鸡米饭",
        "canteenName": "北苑食堂",
        "stallName": "一楼快餐 3 号口",
        "priceCents": 1500,
        "supplyStatus": "SOLD_OUT",
        "avgScores": {
          "taste": 4.4,
          "price": 4.1,
          "portion": 4.3,
          "supply": 4.5,
          "hygiene": 4.2
        },
        "wantVoteCount": 87
      }
    ],
    "total": 2,
    "page": 1,
    "size": 10
  }
}
```

### 3.4 结构化反馈、督办与内容安全（P3：`feedback/`，对应 `FR-211 ~ FR-218`、`NFR-503`）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/stall-dishes/{stallDishId}/reviews` | 分页查看某档口菜品的公开评价列表（匿名昵称，不含内部备注与问题回复；菜品已下架时返回 `404`） | `VISITOR`（全部） | Query: `page`, `size` | `404`, `2003` |
| `POST` | `/api/reviews` | 学生提交五维评价（若勾选 `problemTypes` 则同事务建 `feedback_ticket`） | `STUDENT` | `{ "stallDishId", "tasteScore", "priceScore", "portionScore", "supplyScore", "hygieneScore", "content", "problemTypes": ["PORTION_LESS"] }` | `400`, `401`, `403`, `409`, `2003`, `3001` |
| `PUT` | `/api/reviews/{id}` | 学生修改本人评价（置 `isEdited=true`；新增问题类型可补建单，不可撤销已建单） | 评价作者本人 | 同上评分与内容字段 | `403`, `404`, `3002` |
| `DELETE` | `/api/reviews/{id}` | 学生删除本人评价（未进入处理流程的 `PENDING` 条目同步清理；`ACCEPTED / PROCESSING / REPLIED / REJECTED / CLOSED` 条目解除 `review_id` 关联并保留问题条目与轨迹，见 `UC-202b`） | 评价作者本人 | Path: `id` | `403`, `404` |
| `GET` | `/api/my/feedback-tickets` | 学生查看本人提交的问题条目列表、当前状态、回复/拒绝理由与公开轨迹（含菜品已下架条目） | `STUDENT` | Query: `status`, `page`, `size` | `401` |
| `GET` | `/api/feedback-tickets/{id}` | 查看单条问题条目详情与流转轨迹（作者不含 `internalRemark`；非作者学生返回 `403`；内部角色按数据范围返回） | 问题作者本人 / 有权内部角色 | Path: `id` | `401`, `403`, `404`, `1006` |
| `POST` | `/api/feedback-tickets/{id}/close` | 学生确认问题已解决并关闭（仅 `REPLIED -> CLOSED`） | 问题作者本人 | `{ "publicNote": "分量已改善" }` | `403`, `3003` |
| `GET` | `/api/feedback-tickets` | 内部角色按数据范围检索问题条目（支持按状态、超时 48h/72h、是否督办筛选） | `STALL_STAFF`、`CANTEEN_ADMIN`、`SCHOOL_ADMIN` | Query: `canteenId`, `stallId`, `status`, `overdueOnly`, `escalatedOnly`, `page`, `size` | `403`, `1006` |
| `POST` | `/api/feedback-tickets/{id}/accept` | 受理问题条目并锁定 `handler_id`（`PENDING -> ACCEPTED`，乐观锁 `version`） | 本档口员工 / 本食堂管理员 | `{ "version": 0, "internalRemark": "已通知厨师核查" }` | `403`, `1006`, `3003`, `3004` |
| `POST` | `/api/feedback-tickets/{id}/process` | 开始处理（`ACCEPTED -> PROCESSING`，仅原受理人，不重置 72h 计时） | 当前 `handler_id` | `{ "version": 1, "publicNote": "正在核查打菜克重" }` | `403`, `3003`, `3004` |
| `POST` | `/api/feedback-tickets/{id}/reply` | 提交正式回复并通知学生（仅 `PROCESSING -> REPLIED`，须先进入处理中，见 `FR-214 / feedback-state.puml`） | 当前 `handler_id` | `{ "version": 2, "replyContent": "已加配标准量勺...", "internalRemark": "..." }` | `400`, `403`, `3003`, `3004` |
| `POST` | `/api/feedback-tickets/{id}/reject` | 拒绝问题条目并必填学生可见理由（仅 `PENDING/ACCEPTED -> REJECTED`；仅本食堂管理员可执行且可越过他人受理锁定，档口员工无权拒绝，见 `FR-215 / UC-205`） | `CANTEEN_ADMIN`（本食堂管理员） | `{ "version": 1, "rejectReason": "该菜品当日已停售，请核对窗口" }` | `403`, `1006`, `3003`, `3004`, `3005` |
| `POST` | `/api/feedback-tickets/{id}/supervise` | 校方对 48h/72h 超时条目发起督办（仅写督办记录与红标，严禁改状态/回复） | `SCHOOL_ADMIN` | `{ "note": "已超 48h 未受理，请食堂当日反馈" }` | `403`, `3006` |
| `POST` | `/api/reviews/{id}/reports` | 学生举报违规评价（先发后审，同人同评价防重） | `STUDENT` | `{ "reportType": "ABUSE", "reportDesc": "存在人身攻击言论" }` | `401`, `404`, `3007` |
| `POST` | `/api/ops/reports/{id}/audit` | 平台运营审核举报（通过则隐藏评价并记录审核理由，驳回则恢复常态） | `OPERATOR` | `{ "decision": "APPROVED_HIDE", "auditReason": "违反社区文明规范" }` | `403`, `404`, `409` |
| `POST` | `/api/reviews/{id}/images/presign` | 获取评价附图直传签名 URL（**P1 `FR-218`**，待 OSS 接入后启用） | 评价作者本人 | `{ "fileName": "dish.jpg", "contentType": "image/jpeg" }` | `403`, `501` |

#### v0.1 已实现范围与联调约定

本轮提供 `POST /api/reviews`、公开评价列表与“我的反馈”基础列表。编辑、删除、工单状态流转、详情轨迹、督办、举报和图片业务留待后续迭代；上表列出了这些接口的完整规划。

- 提交评价的五项评分须全部填写为 1 至 5 的整数。`content` 可空，最多 1000 个 Unicode 码点。`problemTypes` 可省略、为 `null` 或空数组；最多 6 项，元素不可为 `null`，重复项合并。合法值为 `FOREIGN_OBJECT`（异物）、`PORTION_LESS`（分量不足）、`PRICE_ABNORMAL`（价格异常）、`LONG_QUEUE`（排队过长）、`HYGIENE`（卫生）、`OTHER`（其他）；选择 `OTHER` 时正文须含非空白说明。参数非法返回 `400/400`。
- 作者取自当前会话，档案、档口和食堂归属取自 `DishService.requireReviewable(stallDishId, now)`，客户端提供的归属字段不参与写入。匿名请求返回 `401/401`，非学生返回 `403/403`。提交及本人列表均实时核验账号、会话和数据库角色；账号停用、首登未改密、会话失效分别返回 `403/1003`、`403/1004`、`401/401`。
- 自然日由服务端 `Asia/Shanghai` 时间确定。同一学生、档口菜品、自然日由数据库唯一键防重，重复返回 `409/3001`。多选问题只建一张 `PENDING` 工单及一条初始日志，任一步写入失败全部回滚。无问题时，提交响应中的 `ticketId` 和 `ticketStatus` 为 `null`；响应字段见下例。
- 公开评价列表仅返回可见普通评价，按创建时间、评价 ID 倒序分页。记录字段为 `authorNickname`、五项 `*Score`、`content`、`isEdited`、`createdAt`，不含账号标识或工单信息。正文按普通文本存取，客户端须用文本组件展示。菜品不存在、已下架或档口不可公开时，提交和公开列表均返回 `404/2003`。
- 提交资格由菜品域校验，与公开查询分开。日期以 Asia/Shanghai 为准。仍在架的在售菜品可评价，售罄仅在最后有售日期为当天时可评价。限时或试供区间已开始且与当天相交，或当天此前有确认供应记录时，可评价。区间按左闭右开计算，零点结束计前一日。
- 上架和供应状态变更记录最近有售日期，切换状态时保留原区间已发生的供应。改价及重复保存售罄不延长日期。存量数据缺少日期证据时保留空值，恢复在售后恢复评价资格。不满足资格返回 409/409，不写入评价、工单或日志。同日防重仍返回 409/3001。
- “我的反馈”仅查询当前学生，支持六种状态的 `status` 筛选；菜品下架后仍可查看。基础列表记录字段为 `ticketId`、`reviewId`、`stallDishId`、`stallId`、`canteenId`、`dishName`、`stallName`、`canteenName`、`problemTypes`、`status`、`submittedAt`。本轮新工单均为 `PENDING`，暂不返回回复、拒绝理由与流转轨迹。两个列表均使用 §1.2 的分页结构，非法页码、页大小或状态返回 `400/400`。

`DishController` 在详情和搜索的响应组装层调用 `com.foodview.feedback.service.ReviewSummaryService`，`DishService.requireListed` 保持不依赖反馈域：

```java
ReviewVO.Scores summarizeArchive(Long dishArchiveId)
Map<Long, ReviewVO.Scores> summarizeArchives(Collection<Long> dishArchiveIds)
```

`ReviewVO` 位于 `com.foodview.feedback.vo`。`Scores` 含 `taste`、`price`、`portion`、`supply`、`hygiene` 五个数值字段，可直接作为详情和搜索结果的 `avgScores`。单档案无可见评价返回 `null`；批量结果省略无评价的档案键，空集合不查库。按档案汇总全部档口的可见普通评价，保留下架历史评分，排除隐藏、删除评价和试供定向反馈。搜索页一次传入本页档案 ID，避免逐条查询。服务仅依赖反馈域 Mapper，不调用菜品服务；详情和搜索已接入，菜品域服务保持不依赖反馈域。评价成功后，搜索页按档案刷新当前结果中的评分，保留筛选条件、已加载分页和浏览位置；刷新失败时保留列表并提供重试。

**典型示例：`POST /api/reviews`（提交评价并自动建单）与 `POST /api/feedback-tickets/{id}/accept`（后续迭代的乐观锁冲突 `409`）**

```json
// POST /api/reviews Request
{
  "stallDishId": 201,
  "tasteScore": 4,
  "priceScore": 3,
  "portionScore": 2,
  "supplyScore": 4,
  "hygieneScore": 4,
  "content": "味道不错，但今天中午鸡块明显比平时少一半",
  "problemTypes": ["PORTION_LESS"]
}

// Response 200 OK
{
  "code": 0,
  "message": "ok",
  "data": {
    "reviewId": 9001,
    "ticketId": 3042,
    "ticketStatus": "PENDING",
    "submittedAt": "2026-04-24 12:18:30"
  }
}
```

```json
// POST /api/feedback-tickets/3042/accept 并发被他人先受理时的 409 Conflict 响应
{
  "code": 3004,
  "message": "该问题条目已被其他处理人受理或状态已变更，请刷新后重试",
  "data": null
}
```

### 3.5 菜单共创（P4：`cocreation/`，对应 `FR-321 ~ FR-325`）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/dishes/{archiveId}/want-vote` | 查询档案总票数和本人投票状态 | `VISITOR`（全部） | Path: `archiveId` | `400`, `401`, `403`, `2003`, `501` |
| `PUT` | `/api/dishes/{archiveId}/want-vote` | 学生投想尝票，每人每个档案一票 | `STUDENT` | Path: `archiveId` | `400`, `401`, `403`, `2003`, `4001`, `501` |
| `DELETE` | `/api/dishes/{archiveId}/want-vote` | 学生撤销本人的想尝票 | `STUDENT` | Path: `archiveId` | `400`, `401`, `403`, `404`, `2003`, `501` |
| `GET` | `/api/proposals/matches` | 提交前查询同名菜品档案 | `STUDENT` | Query: `proposedName` | `400`, `401`, `403` |
| `POST` | `/api/proposals` | 学生提交新品建议（进入 `PENDING` 待运营审核） | `STUDENT` | `{ "proposedName": "番茄肥牛米线", "expectedStallId": 5, "description": "..." }` | `400`, `401`, `403`, `501` |
| `GET` | `/api/proposals` | 分页查看已审核通过的新品建议列表及票数 | `VISITOR`（全部） | Query: `page`, `size`, `sortBy` | `400` |
| `POST` | `/api/ops/proposals/{id}/audit` | 审核新品建议并通知提交人 | `OPERATOR` | `{ "decision": "APPROVED" }` | `400`, `401`, `403`, `1003`, `1004`, `404`, `409`, `500`, `501` |
| `PUT` | `/api/proposals/{id}/vote` | 学生给已通过的新品建议投票（与 `want_vote` 独立） | `STUDENT` | Path: `id` | `400`, `401`, `403`, `404`, `4002`, `409` |
| `DELETE` | `/api/proposals/{id}/vote` | 学生撤销新品建议票 | `STUDENT` | Path: `id` | `400`, `401`, `403`, `404`, `4002`, `409` |
| `GET` | `/api/trials/current` | 查询指定档口菜品当前试供 | `STUDENT`、`CANTEEN_ADMIN` | Query: `stallDishId` | `400`, `401`, `403`, `1006`, `2003` |
| `POST` | `/api/trials` | 食堂管理员为本食堂档口发起试供（实际时长 24～336 小时，含两端，调 P2 置 `TRIAL_LIMITED`） | `CANTEEN_ADMIN` | `{ "stallDishId": 205, "startAt": "2026-04-25 10:30:00", "endAt": "2026-05-05 20:00:00", "description": "春季新品试供" }` | `400`, `401`, `403`, `1006`, `2003`, `4003`, `4004`, `4006` |
| `POST` | `/api/trials/{id}/feedbacks` | 学生提交试供定向反馈（五维评分 + 是否希望转正） | `STUDENT` | `{ "tasteScore": 5, "priceScore": 4, "portionScore": 4, "supplyScore": 5, "hygieneScore": 5, "wantPromote": true, "comment": "希望常驻" }` | `400`, `401`, `4005`, `4006` |
| `POST` | `/api/trials/{id}/end` | 食堂管理员提前结束试供（调 P2 下架本档口菜品，保留历史数据供 FR-324 汇总） | `CANTEEN_ADMIN` | 无请求体 | `401`, `403`, `404`, `409`, `1006`, `4006` |
| `POST` | `/api/trials/{id}/promote` | 食堂管理员确认试供菜品转正（调 P2 恢复本档口常规在售；不转正时保持 `ENDED` 与下架状态，见 `UC-307` 备选流 2a；已明确选择“不转正”后能否再转正为 SRS 待决项） | `CANTEEN_ADMIN` | `{ "regularPriceCents": 1800 }` | `403`, `1006`, `4006` |
| `GET` | `/api/co-creation/rankings` | 查看共创排名（按 `FR-324`：`tab=TRIAL_ENDED` 仅返回已结束试供的菜品排名，按档案想尝票优先、同票按该档案纳入排名的全部试供反馈五维均分；`tab=REGULAR_WANT` 单列常规在档菜品想尝票，二者不混排） | `VISITOR`（全部） | Query: `tab`（`TRIAL_ENDED`/`REGULAR_WANT`）, `canteenId`, `page`, `size` | `400` |

**试供（FR-323，UC-304、UC-305）**

发起和查询返回 `trialId`、`stallDishId`、`status`、`description`、`startAt`、`endAt`、`acceptingFeedback`。没有进行中记录时查询返回 `data: null`。管理员限本食堂，学生只查公开在架菜品。时间使用上海时间，精确到秒。创建时结束时间必须晚于当前时间。同一档口菜品只能有一条 `IN_PROGRESS`，含未来开始的活动。

- 只有 `startAt <= now < endAt` 且仍在进行时才接受反馈或提前结束。五项评分各为 1～5 的整数，必须选择是否希望转正，说明和意见各最多 500 个 Unicode 码点。每名学生每次试供限反馈一次，只写入 `trial_feedback`。
- 手动结束和提交反馈成功均返回 `data: null`。手动结束记录实际结束时间。到期任务默认每轮结束 60 秒后再次扫描，按计划结束时间结算，失败的单条记录留待下轮重试。仅下架对应档口菜品，保留原时间窗和反馈。排名与转正分别由 FR-324、FR-325 处理。

**想尝票（FR-321，UC-301）**

从档口菜品详情取 `dishArchiveId` 作为路径参数，不能使用 `stallDishId`。三个请求都不需要请求体。成功时均返回当前档案的最新统计，例如学生投票后：

```json
{"code":0,"message":"ok","data":{"wantVoteCount":7,"voted":true}}
```

- 访客和非学生只能查询，`voted` 为 `false`。学生身份由登录会话确定，不接受代投或代撤。
- 非正整数返回 400。档案不存在或已合并返回 404（2003）。同一档案跨档口共用票数，重复投票返回 409（4001），未投票时撤销返回 404（404）。客户端遇到投票状态冲突时重新查询。
- 档案表依赖 V3，缺表返回 501。票数来自 V5 的 `want_vote`，不与新品建议票混算。

**新品建议提交与投票（FR-322）**

- 提交前按菜名查询，去除首尾空白后返回最多 5 个同名有效档案（`id`、`dishName`、`category`）。学生可按档案 ID 投想尝票，也可继续提交。查询不写入建议或票数。高度相似的判定规则待确认。
- 通过食堂列表和食堂详情按名称选择启用的档口，选择“不限档口”时省略 `expectedStallId`。原档口已停用时建议仍可见，档口及食堂名称为空。
- 提交时菜名和描述去除首尾空白后分别限 1～64 和 1～500 个 Unicode 码点。成功返回建议 ID，初始状态为 `PENDING`。期望档口可不填。指定档口时仅接受启用的档口，档口表未就绪时返回 `501`。
- 列表仅返回 `APPROVED`。默认第 1 页，每页 20 条，最多 100 条。`sortBy=LATEST` 按审核时间倒序，`VOTES` 优先按票数倒序，再按审核时间倒序，时间相同按 ID 倒序。每条包含 `id`、`proposedName`、`description`、`expectedStallId`、`expectedCanteenName`、`expectedStallName`、`voteCount` 和当前学生的 `voted`，访客及其他角色的 `voted` 为 false。
- 学生只能操作自己的建议票。建议未通过审核时投撤票均返回 HTTP 409、业务码 4002。重复投票返回 409，建议不存在或撤销本人未投的票返回 404。成功时返回空数据。

**新品建议审核（FR-322，UC-303）**

平台运营通过 `POST /api/ops/proposals/{id}/audit` 审核 `PENDING` 状态的建议。`id` 必须为正整数，`decision` 必填，只接受下表中的两个字符串值。

| 操作 | 请求体示例 | 处理结果 |
| --- | --- | --- |
| 通过 | `{"decision":"APPROVED"}` | 状态改为 `APPROVED`，清空驳回理由。公开展示和投票由后续接口提供。 |
| 驳回 | `{"decision":"REJECTED","rejectReason":"已有同类菜品"}` | 状态改为 `REJECTED`。驳回理由去掉首尾空白后须为 1～500 个 Unicode 码点，保存后通过站内通知发给提交人。 |

- 审核成功返回 `200` 和 `{"code":0,"message":"ok","data":null}`。后端在同一事务中更新建议状态、记录审核人和审核时间，并向提交人发送一条 `PROPOSAL_AUDITED` 站内通知。通知写入发生数据库异常时返回 `500/500`，审核结果一并回滚。
- 缺少有效令牌返回 `401/401`，非运营角色返回 `403/403`。请求参数校验通过后，服务端按 §3.1 复核账号与会话。账号停用返回 `403/1003`，会话过期或已吊销返回 `401/401`，首登未改密返回 `403/1004`。
- 路径参数、审核决定或驳回理由不合法时返回 `400/400`。
- 建议不存在返回 `404`。重复审核或并发审核时，只有首次更新生效，后续请求返回 `409`，不会重复发通知。
- 查询建议时若尚未创建 `dish_proposal` 表，返回 `501/501`。该表由 V5 提供。

### 3.6 食堂与校方聚合数据（P5：`analytics/`，对应 `FR-431 ~ FR-433`）

| 方法 | 路径 | 功能说明 | 允许角色 | 核心请求参数 / Body | 关键错误码 |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/api/analytics/dashboard` | 多维聚合看板（食堂管理员限本食堂，校方管理员可看全校；档案票数不按档口重复累加） | `CANTEEN_ADMIN`、`SCHOOL_ADMIN` | Query: `canteenId`, `stallId`, `dishArchiveId`, `granularity`（`DAY`/`WEEK`/`MONTH`）, `startDate`, `endDate` | `403`, `1006`, `5001` |
| `GET` | `/api/analytics/price-history` | 查询档口菜品价格变更时间线 | `CANTEEN_ADMIN`、`SCHOOL_ADMIN` | Query: `stallDishId`, `canteenId`, `startDate`, `endDate`, `page`, `size` | `403`, `1006` |
| `GET` | `/api/analytics/ops-pending-queue` | 平台运营统一待审只读队列（只读聚合 P3 待审举报 + P4 待审新品建议） | `OPERATOR` | Query: `itemType`（`ALL`/`REPORT`/`PROPOSAL`）, `page`, `size` | `403` |
| `GET` | `/api/analytics/dashboard/export` | 导出当前筛选条件下的聚合数据 CSV（**P1 `FR-433`**，返回 `text/csv; charset=UTF-8`） | `CANTEEN_ADMIN`、`SCHOOL_ADMIN` | 同 `/api/analytics/dashboard` 查询参数 | `403`, `1006`, `5002` |

---

## 4. 三方交叉核对结果（后端代码 vs 前端调用 vs OpenAPI）

对当前仓库 `backend/`、`frontend/` 与 OpenAPI 规范现状逐项比对，结果如下：

| 核对项 | 后端实现现状 | 前端 `src/api/` 与 `src/request/` 现状 | Swagger / OpenAPI 现状 | 核对结论与发现的不一致/差距 |
| --- | --- | --- | --- | --- |
| `GET /api/ping` | `PingController.java` 已实现，返回 `{code:0, message:"ok", data:{status:"up"}}` | `src/api/ping.ts` 调用 `request<PingResult>("/ping")`，`pages/index/index.vue` 已消费 | `pom.xml` 未引入 `springdoc-openapi`，无自动生成 OpenAPI JSON | **前后端完全一致**；待引入 OpenAPI 后补齐自动文档。 |
| `GET /api/actuator/health` | `application.yml` 已配置仅暴露 `health` | 前端不调用 | Actuator 端点不纳入业务 OpenAPI | **符合安全收敛规范**。 |
| 统一信封与错误处理 | `ApiResponse` 已定义；`ErrorCode` 已拆分为 `httpStatus` 与业务 `code`（含 `400/401/403/404/409/500/501`、`1001~1006` 和 `4001~4006`）；`GlobalExceptionHandler` 已统一映射 `BizException`、参数校验、`MethodArgumentTypeMismatchException`、`NoResourceFoundException` 与 `500`；过滤器链 `401/403` 信封处理器已注册 | `src/request/index.ts` 已自动注入 `Authorization: Bearer <token>`，当前会话失效时清除 Token 并合并提示。HTTP 403 或 HTTP 401 且业务码为 `1002` 时保留会话，并在类型层限制仅使用 `uni.request` 原生支持的 HTTP 方法（不发送小程序不支持的 `PATCH`） | 未生成 | **P1 公共层与前后端已对齐**；后续由 P2–P5 在 `ErrorCode` 预留号段（`2xxx~5xxx`）追加各域业务码。 |
| 业务接口 | 账号、目录、首评与反馈列表、想尝票、新品建议及试供的实现和验证范围见 §5.4 | 账号与目录页面已接入；`src/api/feedback.ts` 和 `pages/feedback/` 提供首评与我的反馈。菜品详情已接入想尝票，首页已接入新品建议页，运营审核页面尚未接入。 | `springdoc-openapi` 未接入 | 自动化及人工验收按模块记录；接口清单不代表全部已实现。 |

---

## 5. 接口验证记录与未验证清单

### 5.1 验证环境与范围

- 骨架接口的自动化依据见 §5.2。项目基线为 JDK 25，未接入 Swagger。下列联调只覆盖列出的路径和场景。
- 本地以 `439e23b` 为基线组合 #28（含 #31）、#25、#32 与 #35 的代码，在隔离的 MySQL 8.4 空库执行 V2、V3，用合成账号经 Nginx 调用 HTTP 接口。验证了运营建号、错误绑定拒绝、重复用户名、首登改密、调岗后旧档口拒绝、停用及重新启用后旧会话失效。仅有 V2 的环境不能据此认定可正常绑定档口。
- `SecurityFilterChainTest` 验证去空格后的用户名长度。在临时组合环境另用 MySQL 回查，非法长度和重复用户名均未增加账号，3 位和 64 位用户名按去空格后的值入库。真实微信、备案域名与真机验收仍待完成。

### 5.2 已有自动化测试覆盖记录

| 测试用例（`PingControllerTest.java`） | 覆盖接口 / 机制 | 场景类型 | 预期 HTTP / 信封结果 | 状态 |
| --- | --- | --- | --- | --- |
| `pingWrapsThePayloadInTheEnvelope` | `GET /ping`（运行时 `/api/ping`） | 正常场景 | `200` + `code=0, message="ok", data.status="up"` | 已在仓库 CI（JDK 25）通过；本机待装 JDK 25 后复跑 |
| `bizExceptionKeepsItsStatusCodeAndEnvelope` | `GET /failing`（`BizException(ErrorCode.NOT_FOUND, "菜品不存在")`） | 业务异常场景 | `404` + `code=404, message="菜品不存在", data=null` | 已在仓库 CI（JDK 25）通过 |
| `noResourceIsNotFound` | `GET /missing`（`NoResourceFoundException`） | 路由异常场景 | `404` + `code=404`（不误落入 500 兜底） | 已在仓库 CI（JDK 25）通过 |

### 5.3 待环境就绪后的本地实测命令清单

在安装 JDK 25 并启动 Docker Desktop 后，按以下顺序执行本地接口与权限实测：

```powershell
# 1. 启动本地 MySQL 8.4 并启动后端服务
docker compose up -d
cd backend; .\mvnw.cmd spring-boot:run

# 2. 正常与异常场景探活（新终端执行）
curl.exe -i http://localhost:8080/api/ping
curl.exe -i http://localhost:8080/api/actuator/health
curl.exe -i http://localhost:8080/api/no-such-route

# 3. 业务模块落地后补充权限与状态机实测（预期 401 / 403 / 409）
# 未携带 Token 访问写接口 -> 预期 401 + {"code":401,...}
curl.exe -i -X POST http://localhost:8080/api/reviews -H "Content-Type: application/json" -d "{}"
# 档口员工越权修改他档口价格 -> 预期 403 + {"code":1006,...}
# 校方管理员尝试调用 /reply 篡改处理结果 -> 预期 403 + {"code":403,...}
```

### 5.4 明确标注：当前已实现与未实测接口清单

- **骨架与账号域**包含 `GET /api/ping`、`GET /api/actuator/health` 和 §3.1 的 9 个业务接口。本分支的 `MockMvc` 用例覆盖账号请求校验、角色限制和错误信封。MySQL 8.4 上的 `AccountFlywayIT` 来自 [CI 分支 #28](https://github.com/tju-se-design/foodview/pull/28)，组合验证条件见 §5.1。
- **双端验证**　[#24 评审记录](https://github.com/tju-se-design/foodview/pull/24) 对应原版模拟器流程。新版本在 H5 验证了登录返回、改密和一次性凭据弹窗。微信开发者工具已验证内部登录、终端审计和标读后重查，自动导航出现超时，仍需人工核对自然返回和原生弹窗。
- **P4 试供（4 个）** `TrialFlowIT` 覆盖本食堂权限、并发发起、反馈去重、手动及到期下架、回滚和 V5.1 跨日供应日期。
- **P4 想尝票（3 个）** `WantVoteIT` 覆盖跨档口计票、学生权限、撤销后重投及并发投撤。详情页按档案 ID 加载票数和本人状态。
- **P4 新品建议匹配、提交、列表及投撤票（5 个）** `ProposalFlowIT` 覆盖档口名称、同名提示、建议审核及通知、列表可见性、投撤票并发与想尝票隔离。
- **P4 新品建议审核（1 个）** 已实现 `POST /api/ops/proposals/{id}/audit`。`ProposalReviewControllerTest` 和 `ProposalReviewServiceTest` 覆盖权限、参数校验、状态流转和通知。使用合成账号和独立的 MySQL 8.4 测试表进行 HTTP 联调，确认两名运营并发审核只产生一条通知，通知写入失败时建议仍为 `PENDING`。审核页面联调待验证。
- **P3 首评与反馈列表（3 个）** 已实现 `POST /api/reviews`、`GET /api/stall-dishes/{stallDishId}/reviews` 和 `GET /api/my/feedback-tickets`，字段及均分服务见 §3.4。`ReviewServiceIT` 在隔离的 MySQL 8.4 中执行 V2 至 V4，覆盖参数、实时权限、防重并发、事务回滚、分页与隐私、上海跨日和下架历史评分；`ReviewSummaryServiceTest` 覆盖单个及批量查询约定。复现：Docker 运行时，在 `backend/` 执行 `mvn -B verify`（JDK 25；无 Maven 时用 `./mvnw`）。`DishControllerTest` 与 `ReviewServiceIT` 验证详情和搜索的真实均分组装。前端及 H5 验收见 §5.5；微信开发者工具与真机尚未验收。
- **其余接口清单**（P2 条目尚未同步 #32 的合并结果，P2 实现范围以该 PR 和代码为准）
  - 食堂与档口域（4 个）：`/api/canteens`、`/api/canteens/{id}`、`/api/admin/stalls`、`/api/admin/stalls/{id}`。
  - 菜品与供应域（10 个）：`/api/dishes/search`、`/api/stall-dishes/{id}`、`/api/dishes/{archiveId}/compare`、`/api/admin/stalls/{stallId}/dishes`、`/api/admin/stall-dishes/{id}/listing`、`/api/staff/stall-dishes/{id}/supply`、`/api/staff/stall-dishes/{id}/price`、`/api/ops/dish-archives/duplicates`、`/api/ops/dish-archives/merge`、`/api/ops/dish-archives/duplicates/dismiss`。
  - 结构化反馈与内容安全域（13 个，待实现）：`/api/reviews/{id}`（PUT/DELETE）、`/api/feedback-tickets`（GET）、`/api/feedback-tickets/{id}`（GET）、`/api/feedback-tickets/{id}/accept|process|reply|reject|close|supervise`、`/api/reviews/{id}/reports`、`/api/ops/reports/{id}/audit`、`/api/reviews/{id}/images/presign`。
  - 菜单共创域（2 个）包括 `/api/trials/{id}/promote`、`/api/co-creation/rankings`。
  - 聚合数据域（4 个）：`/api/analytics/dashboard`、`/api/analytics/price-history`、`/api/analytics/ops-pending-queue`、`/api/analytics/dashboard/export`。

### 5.5 P3 首评页面验收

前置条件：JDK 25、Node 26、pnpm 12 和 Docker。人工联调使用已初始化至 V4 的独立测试库、合成学生与档口员工账号，以及至少两个指向同一菜品档案的在架档口菜品。数据库初始化与状态调整由测试维护者执行，勿使用真实学生数据或删除开发库来准备验收。

自动化检查：

```bash
cd backend
mvn -q -DskipTests compile
mvn -B verify
cd ../frontend
node --test tests/*.test.cjs
pnpm type-check
pnpm build:h5
pnpm build:mp-weixin
```

启动后端及 `pnpm dev:h5` 后，按以下顺序检查：

1. 访客从详情进入“去评价”，登录学生账号后应回到原菜品表单；档口员工直接访问评价页或我的反馈应被阻止。
2. 缺少任一评分、选择“其他”却未填说明时不得提交。五项评分与多个问题一起提交后，应显示一张“待受理”工单；返回详情须刷新均分和第一页公开评价。
3. 同日再次提交同一档口菜品，应收到 `409/3001`，页面保留说明并禁用重复提交。不勾选问题的评价应成功，但不新增工单。
4. 从首页进入“我的反馈”，检查档口归属、初始状态、筛选、空态及网络失败后的重试。菜品下架后原工单仍可查看；下架期间提交评价应返回 `404/2003`。
5. 在另一个档口评价同一菜品档案，详情与搜索结果应使用相同的跨档口均分，各档口公开列表只显示本档口评价。会话撤销后刷新“我的反馈”，旧列表应清空并提示登录。

2026-12-29 在独立 MySQL 8.4、后端 dev profile 和合成账号下完成以上 H5 流程，检查了 390×844 与 1280×900 布局。后端 136 项单元测试、72 项集成测试及前端 46 项页面逻辑测试通过；前端使用 Node 26.15.0、pnpm 12.18.0 完成类型检查和双平台生产构建。H5 登录使用开发测试入口，未验证真实微信 code 换取 openid。微信开发者工具、真实微信授权与真机 HTTPS 域名验收仍待环境就绪，生产构建通过不代表小程序运行时已验收。
