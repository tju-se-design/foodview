# 食见 FoodView

[![CI](https://github.com/tju-se-design/foodview/actions/workflows/ci.yml/badge.svg)](https://github.com/tju-se-design/foodview/actions/workflows/ci.yml)
[![Milestones](https://img.shields.io/badge/GitHub-Milestones-2563eb)](https://github.com/tju-se-design/foodview/milestones)
[![Releases](https://img.shields.io/badge/GitHub-Releases-059669)](https://github.com/tju-se-design/foodview/releases)
[![Issues](https://img.shields.io/badge/GitHub-Issues-d97706)](https://github.com/tju-se-design/foodview/issues)

> 面向高校的校园餐饮信息服务平台，以单道菜品为中心，把食堂和档口的菜品、价格、供应状态与学生反馈集中到一处。

食见服务六类角色（对应四类校园群体）：**校外访客**（公开只读）、**在校学生**（微信授权登录）、**档口员工**与**食堂管理员**（经营方维护与反馈处理）、**校方管理员**（全校聚合看板与超时督办），以及**平台运营**（内部账号分配、内容与建议审核、争议菜品合并）。学生在平台查某道菜今天哪个档口在做、什么价格、别人怎么评价；食堂能看到哪些问题被反复提出；校方拿到的是按食堂、档口、菜品和时间段聚合的反馈数据；访客在进校之前就能知道去哪个食堂、几点开门、大概花多少钱。

---

## 工程交付物与文档总入口

| 类别 | 交付物 | 入口与当前状态 |
| --- | --- | --- |
| **工程规范** | 目录结构、Git 流程、编码与推迟决策 | [CONVENTION.md](CONVENTION.md)（中文） · [AGENTS.md](AGENTS.md)（英文镜像） · [docs/PLAN.md](docs/PLAN.md) |
| **1. 需求调研** | 校园餐饮干系人访谈与问卷证据 | `docs/RESEARCH.md`（建设中，待合入） |
| **2. 用户故事与跟踪** | Issue 驱动需求、缺陷与里程碑 | [全部 Issues](https://github.com/tju-se-design/foodview/issues) · [`story` 用户故事](https://github.com/tju-se-design/foodview/issues?q=is%3Aissue+label%3Astory) · [`bug` 缺陷闭环](https://github.com/tju-se-design/foodview/issues?q=is%3Aissue+label%3Abug) · [Milestones](https://github.com/tju-se-design/foodview/milestones) |
| **3. 需求规格基线** | 软件需求规格说明书（`FV-SRS-001 v1.0`） | [docs/SRS.md](docs/SRS.md) · [Releases / Tags](https://github.com/tju-se-design/foodview/releases) |
| **4. 需求分析模型** | 27 份 PlantUML 源码、用例/类/状态/顺序/活动图 | [docs/models/](docs/models/)（全部 `.puml` 源码） · `docs/REQUIREMENTS-ANALYSIS.md` / `docs/TRACEABILITY-MATRIX.md`（按 27 份模型翻新中） |
| **5. 架构与设计规约** | ADR、概要与详细设计（v1.1）、API 契约（55 接口） | [docs/ADR.md](docs/ADR.md) · [docs/Software-Design-Specification.md](docs/Software-Design-Specification.md) · [docs/API-Contract.md](docs/API-Contract.md) |
| **6. 部署与复现** | UML 部署架构图与生产容器部署手册 | [部署架构图](docs/assets/sds/deployment-architecture.png) · [SDS §5 部署视图](docs/Software-Design-Specification.md#5-部署架构与运行视图) · `docs/DEPLOYMENT.md`（规划随 `v0.3` 合入） |
| **7. 迭代、测试与质量** | 里程碑规划、51 条核心测试用例、CI 门禁 | [docs/MILESTONES.md](docs/MILESTONES.md) · [docs/TEST-PLAN.md](docs/TEST-PLAN.md) · [GitHub Actions CI](https://github.com/tju-se-design/foodview/actions/workflows/ci.yml) · `docs/TEST-REPORT.md`（随迭代产出） |
| **8. AI 协作留痕** | AI 使用工具、参与比例与人工把关案例报告 | [AI 使用报告](docs/AI-USAGE-REPORT.md)（迭代记录稿） |

---

## 核心功能模块

### 菜品数字档案

每道菜是一条独立记录，跨食堂、跨档口查询和对比：所属档口、价格、供应状态（在售、售罄、限时）、学生评价摘要。学生按菜名搜索，结果直接列出全校在做这道菜的档口，省掉先选食堂、再选楼层、最后找档口这几个步骤。

### 结构化反馈

评分拆成口味、价格、分量、供应、卫生五个维度，每条反馈可以打上问题类型（异物、分量不足、价格异常、排队过长等）。问题进入六态不可逆处理流程，学生在原处看到状态变化（待受理、已受理、处理中、已回复、已关闭/已拒绝），48h 受理超时与 72h 首次回复超时由校方督办。

### 菜单共创

学生对现有菜品投想尝票，也可以提新品建议（经平台运营审核后公开投票）。食堂发起 1–14 天试供并收集定向反馈，试供结束后按投票和反馈生成共创排名，由食堂管理员决定是否确认转正。

### 面向食堂与校方的数据

按食堂、档口、菜品、时间段（日/周/月）聚合反馈量、五维均分、超时工单和价格变更历史，支撑食堂改进菜品与校方监管。

### 访客就餐参考与账号权限

食堂位置、开放时间、价格区间、菜品分布及全部公开评价摘要对校外访客免登录只读开放；学生通过微信授权登录，内部账号由平台运营统一分配，所有受保护接口均通过实时查库执行数据范围隔离。

---

## 技术栈

| 部分 | 选型 |
| --- | --- |
| 前端 | uni-app（Vue 3 + Vite + TypeScript + Pinia），一套代码编译到 H5 与微信小程序 |
| 后端 | Spring Boot 4.1.2，Java 25，Maven，Spring Security + OAuth2 Resource Server（JWT） |
| 持久层与迁移 | MyBatis-Plus 3.5.18 + Flyway（禁止 `ddl-auto`） |
| 数据库 | MySQL 8.4（`utf8mb4_0900_ai_ci`，本地与生产均容器化运行） |

---

## 本地运行与验证

需要 JDK 25、Node 26 + pnpm 12、Docker。

```bash
docker compose up -d                      # 启动 MySQL 8.4（端口 3306）
cd backend && ./mvnw spring-boot:run      # 启动后端（端口 8080，统一前缀 /api）
cd frontend && pnpm install
cd frontend && pnpm dev:h5                # 启动 H5 开发服务（http://localhost:5173）
```

健康检查：`curl http://localhost:8080/api/actuator/health`。

微信小程序端运行 `cd frontend && pnpm dev:mp-weixin`，再用微信开发者工具打开 `frontend/dist/dev/mp-weixin`。

在仓库根目录进行完整验证。先确认 `docker info` 可用。集成测试通过 Testcontainers 每次启动独立的 MySQL 8.4 空库，运行完自动清理，首次运行需下载测试镜像。无需启动开发库。Docker 不可用时集成测试会失败，不会切换到开发库。只跑单测可在 backend 执行 `./mvnw -B -DskipITs verify`，只跑集成测试用 `./mvnw -B -DskipUTs=true verify`。

```bash
(cd backend && ./mvnw -B verify)
(cd frontend && pnpm type-check && node --test tests/account.test.cjs && pnpm build:h5 && pnpm build:mp-weixin)
```

---

## 当前进度

- **已完成**：前后端工程骨架、双端 CI 门禁、需求规约基线（`FV-SRS-001 v1.0`）、27 份 UML 分析模型、架构决策记录（ADR）、概要与详细设计规约（`FV-SDS-001 v1.1`）、API 契约（55 接口）、迭代里程碑规划与测试计划（51 条可追溯用例）。
- **进行中**：进入 `v0.1` 迭代开发（P1 鉴权与公共底座 → P2 菜品与访客 → P3 评价与反馈 → P4 菜单共创 → P5 看板与压测），详见 [docs/MILESTONES.md](docs/MILESTONES.md) 与 [Pull Requests](https://github.com/tju-se-design/foodview/pulls)。
