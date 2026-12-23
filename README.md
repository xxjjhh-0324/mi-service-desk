# mi-service-desk

小米之家服务工单与预约系统（课程项目，数据全部为合成数据）。

技术栈：Java 21 + Jakarta Servlet 6.0（Tomcat 10.1）+ JDBC（HikariCP）+ MySQL 8.0；前端为静态 HTML / CSS / 原生 JS。

需求唯一来源：`D:\handoffs&reports\doubao\projects\mi-service-desk-requirements.md`。

## 进度

| 里程碑 | 内容 | 状态 |
|---|---|---|
| M0 | Maven war 骨架、数据库结构、`/health` | 已完成（2026-12-15） |
| M1 | 登录、角色、门店/服务/时段 | 已完成（2026-12-15） |
| M2 | 预约、取消/改约、并发防超卖 | 已完成（2026-12-15） |
| M3 | 签到建单、工单状态机、时间线 | 已完成（2026-12-15） |
| M4 | 派单评分/排队、自动与手动派单、walk-in 建单 | 已完成（2026-12-16） |
| M5 | SLA 计时/预警、备件预留/消耗/释放 | 已完成（2026-12-16） |
| M6-F | 前端接入后端：登录页 + 工单看板（真实接口、液态玻璃动效） | 已完成（2026-12-16） |
| M6-G | 看板卡片拖拽流转 + 柔和位移动效 | 已完成（2026-12-16） |
| M6-H | 抽屉备件操作：门店库存列表 + 工单备件记录 + 预留/领用/释放 | 已完成（2026-12-16） |
| M6-I | 指标看板：等待、SLA、利用率、缺件率、Gini（`GET /dashboard/summary`） | 已完成（2026-12-16） |
| M6-J | 顾客进度页：我的工单/预约、状态、预计完成、SLA、时间线 | 已完成（2026-12-16） |
| M6-K | 评价：1–5 星 + 文字，一单一评，关单后可评 | 已完成（2026-12-16） |
| M6-L | 预约页 + 时段已满置灰 + 「可能缺件，到店确认」黄色提示 | 已完成（2026-12-16） |
| M7 | 仿真：30 天步进模型、基线 A/先到先得与 B/只看技能、完整策略、消融（去 SLA/公平/备件）、aging 6；看板「仿真对比」入口（管理员）；200 线程防超卖与同幂等键 10 并发测试 | 已完成（2026-12-16） |
| M8 | ArchUnit 架构规则（7 条：核心不依赖 Servlet、核心不依赖 web、dao 不依赖 service、simulation 依赖受限等）、源码一致性冒烟（5 项）、§16 演示脚本（登录→预约→签到→自动派单/改派→缺件→领用→看板→流转→评价→仿真八步）、Spring Boot 迁移说明 | 已完成（2026-12-16） |

## 怎么跑

1. 建库（可重复执行）：

   ```
   mysql -u root -p < src/main/resources/db/schema.sql
   ```

2. 灌演示数据（13 个账号、3 门店、5 服务、8 技师、未来 7 天时段；可重复执行，隔天重跑会往后续期）：

   ```
   mysql -u root -p < src/main/resources/db/seed.sql
   ```

3. 配置：`src/main/resources/db.properties`。也可以用环境变量 `DB_URL`、`DB_USER`、`DB_PASSWORD` 覆盖。

4. 构建：`mvn clean package`，产物是 `target/mi-service-desk.war`。改了包名或类名后必须带 `clean`，否则 `target/classes` 里会残留旧 class。

5. 部署：把 war 复制到 Tomcat 的 `webapps/`，运行 `bin/startup.bat`。

6. 验证：`http://localhost:8888/mi-service-desk/api/v1/health`（本机 Tomcat 端口是 8888，不是默认的 8080）。

7. 前端页面：`http://localhost:8888/mi-service-desk/index.html` 登录（演示账号见下），员工进 `board.html` 看板，顾客进 `my.html` 顾客端（我的进度 + 预约 + 评价）。

## 演示账号

密码统一 `demo123`。

| 账号 | 角色 |
|---|---|
| `cust1`、`cust2` | 顾客 |
| `front1` | 前台 |
| `tech1`…`tech8` | 技师 |
| `manager1` | 店长 |
| `admin` | 管理员 |

## 关键文件

| 文件 | 作用 |
|---|---|
| `pom.xml` | 依赖与构建（war，Java 21） |
| `src/main/resources/db.properties` | 数据库连接与连接池大小 |
| `src/main/resources/db/schema.sql` | 16 张表的结构 |
| `src/main/resources/db/seed.sql` | 演示账号、门店、服务、技师、未来 7 天时段 |
| `src/main/java/com/xiaomi/web/AppContextListener.java` | 启动时建连接池、起定时任务，关闭时释放 |
| `src/main/java/com/xiaomi/web/HealthServlet.java` | `GET /api/v1/health` |
| `src/main/java/com/xiaomi/web/AuthFilter.java` | 登录校验，`/api/v1` 下除健康检查和登录外都要登录 |
| `src/main/java/com/xiaomi/web/LoginServlet.java` | `POST /api/v1/auth/login` |
| `src/main/java/com/xiaomi/web/LogoutServlet.java` | `POST /api/v1/auth/logout` |
| `src/main/java/com/xiaomi/web/MeServlet.java` | `GET /api/v1/me` |
| `src/main/java/com/xiaomi/web/StoreServlet.java` | `GET /api/v1/stores` |
| `src/main/java/com/xiaomi/web/ServiceServlet.java` | `GET /api/v1/services` |
| `src/main/java/com/xiaomi/web/SlotServlet.java` | `GET /api/v1/stores/{id}/slots?date=` |
| `src/main/java/com/xiaomi/web/AppointmentServlet.java` | `GET/POST /api/v1/appointments` |
| `src/main/java/com/xiaomi/web/AppointmentDetailServlet.java` | `GET /appointments/{id}`、`POST /{id}/cancel`、`POST /{id}/reschedule` |
| `src/main/java/com/xiaomi/service/AppointmentService.java` | 预约的事务逻辑：条件更新防超卖、幂等、2 小时截止（接口，实现在 `AppointmentServiceImpl.java`） |
| `src/main/java/com/xiaomi/infra/Tx.java` | 事务小工具 |
| `src/main/java/com/xiaomi/infra/Times.java` | 统一时区与时间解析 |
| `src/main/java/com/xiaomi/service/WorkOrderService.java` | 签到建单、walk-in 建单、工单状态机、时间线（接口，实现在 `WorkOrderServiceImpl.java`） |
| `src/main/java/com/xiaomi/dao/WorkOrderDao.java` | `work_order`、`work_order_event` 读写（接口，实现在 `WorkOrderDaoImpl.java`） |
| `src/main/java/com/xiaomi/web/WorkOrderServlet.java` | `GET /api/v1/orders` 工单池、`POST /api/v1/orders` walk-in 建单 |
| `src/main/java/com/xiaomi/web/WorkOrderDetailServlet.java` | `GET /orders/{id}`、`/{id}/timeline`、`/{id}/dispatch-suggestion`、`POST /{id}/status`、`/{id}/assign` |
| `src/main/java/com/xiaomi/dispatch/DispatchScorer.java` | 派单评分纯函数（BR-04 五因子加权） |
| `src/main/java/com/xiaomi/dispatch/QueueRanker.java` | 排队排位纯函数（BR-05 优先级 + aging） |
| `src/main/java/com/xiaomi/service/DispatchService.java` | 派单建议、自动/手动派单与改派（接口，实现在 `DispatchServiceImpl.java`） |
| `src/main/java/com/xiaomi/sla/BusinessCalendar.java` | 营业时间日历纯函数（BR-06：SLA 小时按营业时间累加） |
| `src/main/java/com/xiaomi/service/SlaService.java` | SLA 截止计算与 60 秒扫描预警/超时（接口，实现在 `SlaServiceImpl.java`） |
| `src/main/java/com/xiaomi/service/PartService.java` | 备件预留/消耗/释放（接口，实现在 `PartServiceImpl.java`） |
| `src/main/java/com/xiaomi/dao/SlaPolicyDao.java` | `sla_policy` 只读（接口，实现在 `SlaPolicyDaoImpl.java`） |
| `src/main/java/com/xiaomi/dao/PartDao.java` | `part`/`part_stock`/`order_part` 读写，条件更新保库存不为负（接口，实现在 `PartDaoImpl.java`） |
| `src/main/java/com/xiaomi/web/AdminPartsServlet.java` | `GET /api/v1/admin/parts?storeId=` 门店备件库存（技师限本店） |
| `src/main/java/com/xiaomi/service/DashboardService.java` | 指标看板口径与聚合（接口，实现在 `DashboardServiceImpl.java`） |
| `src/main/java/com/xiaomi/dao/DashboardDao.java` | 指标看板只读查询（接口，实现在 `DashboardDaoImpl.java`） |
| `src/main/java/com/xiaomi/web/DashboardServlet.java` | `GET /api/v1/dashboard/summary?date=` 指标（店长/管理员） |
| `src/main/java/com/xiaomi/web/MyOrdersServlet.java` | `GET /api/v1/orders/mine` 顾客自己的工单（进度页） |
| `src/main/java/com/xiaomi/service/FeedbackService.java` | 评价：一单一评、关单后可评（接口，实现在 `FeedbackServiceImpl.java`） |
| `src/main/java/com/xiaomi/simulation/SimulationEngine.java` | 仿真核心：营业分钟步进（周一至周六 09:00–18:00，周日跳过）、每店每分最多派一单、预约/爽约/流失/备件缺件/返修合成数据 |
| `src/main/java/com/xiaomi/simulation/Strategy.java` | 7 种策略：基线 A（先到先得）、基线 B（只看技能）、Your 完整策略与消融/可选（去 SLA、去公平、去备件检查、aging 6）的权重与开关 |
| `src/main/java/com/xiaomi/simulation/SimulationConfig.java` | 仿真配置与默认值（30 天、3200 预约、种子 20261216、3 店 8 技师）与 JSON 解析 |
| `src/main/java/com/xiaomi/simulation/SimulationResult.java` | 单策略指标（finished/unfinished/abandoned、等待均值/P95、SLA 达成率、平均超时、利用率、Gini、缺件率、一次修复率） |
| `src/main/java/com/xiaomi/simulation/SimulationService.java` | 运行多策略、同种子可复现、输出 CSV/Markdown（标注「模拟数据」）（接口，实现在 `SimulationServiceImpl.java`） |
| `src/main/java/com/xiaomi/simulation/BusinessClock.java` | 仿真用营业时钟（营业分钟 ↔ 时刻） |
| `src/main/java/com/xiaomi/web/SimulationServlet.java` | `POST /api/v1/admin/simulation/run`（管理员），结果另存 CSV/MD 到 `~/.mi-service-desk/simulation/` 或 `mi.simulation.dir` |
| `src/test/java/com/xiaomi/simulation/SimulationEngineTest.java` | 仿真单测：同种子一致、异种子不同、T=0 不变、Your 在默认配置下优于基线、去备件消融改变缺件结果、CSV/MD 列 |
| `src/test/java/com/xiaomi/service/AppointmentConcurrencyTest.java` | 连本机库的并发与幂等测试：200 线程抢 10 时段×4 容量不超卖；同一 `Idempotency-Key` 10 并发只 1 单（用完自动清库回基线） |
| `src/test/java/com/xiaomi/ArchitectureTest.java` | 架构规则（ArchUnit 1.3.0，仅 test 范围）：`service`/`dao`/`dispatch`/`sla`/`simulation` 不依赖 `jakarta.servlet`/`javax.servlet`，不依赖 `web` 层；`dao` 不依赖 `service`；`simulation` 只允许 `model`、`dispatch.DispatchScorer`/`QueueRanker`、`sla.BusinessCalendar`、`service.ApiException`；主代码全在 `com.xiaomi`；核心源码无 Servlet/Spring `import`；web 直接依赖 dao 的类数只打印提示不失败 |
| `src/test/java/com/xiaomi/web/SourceConsistencyTest.java` | 源码一致性冒烟（只读源码文本）：`JobScheduler` 仍调 `slaService.scan()` 且 60 秒周期、`AppContextListener` 仍装配它、预约幂等轮询与唯一键判重仍在、simulation 包齐全、`board.html` 仍有仿真面板与 `api.js` 方法 |
| `src/main/webapp/demos/demo_section16.py` | 规格 §16 八步演示脚本（纯标准库，`--base` 可改地址）：登录→预约→签到→派单建议/自动派/改派→缺件与备件→看板→关单评价→仿真。会新建一条预约/工单/评价，建议先 `mysqldump` 备份、跑完恢复 |
| `docs/migration-spring-boot.md` | M8 迁移说明（规格 §9.8 / G7）：现状分层与依赖、迁移前前提、八步迁移路径、会挡迁移的写法、迁移后要保住的回归口径、工作量粗估 |
| `src/main/java/com/xiaomi/dao/FeedbackDao.java` | `feedback` 表读写（接口，实现在 `FeedbackDaoImpl.java`） |
| `src/main/java/com/xiaomi/dao/TechnicianDao.java` | 技师候选/负载/最近派单时间（接口，实现在 `TechnicianDaoImpl.java`） |
| `src/main/java/com/xiaomi/dao/SettingsDao.java` | `settings` 表只读（派单权重、aging 上限）（接口，实现在 `SettingsDaoImpl.java`） |
| `src/main/java/com/xiaomi/job/JobScheduler.java` | 每 60 秒定时任务：SLA 扫描（FR-S-01） |
| `src/main/resources/db/migrate-m4.sql` | M3→M4 增量：work_order 加 service_type_id 并回填（老库升级时执行一次） |
| `src/main/resources/db/migrate-m5.sql` | M4→M5 增量：sla_policy 与备件/库存种子（老库升级时执行一次） |
| `src/main/java/com/xiaomi/web/ApiServlet.java` | Servlet 父类，统一把异常转成 JSON |
| `src/main/java/com/xiaomi/service/` | `AuthService`、`CatalogService` 接口 + `*Impl` 实现，`ApiException` |
| `src/main/java/com/xiaomi/dao/` | `UserDao`、`StoreDao`、`ServiceTypeDao`、`SlotDao` 接口 + `*Impl` JDBC 实现 |
| `src/main/java/com/xiaomi/infra/PasswordHasher.java` | PBKDF2-HMAC-SHA256 密码哈希 |
| `src/main/java/com/xiaomi/infra/Config.java` | 读 `db.properties`，支持环境变量覆盖 |
| `src/main/java/com/xiaomi/infra/DataSourceFactory.java` | 创建 HikariCP 连接池 |
| `src/main/java/com/xiaomi/infra/Json.java` | 共用的 Jackson `ObjectMapper` |
| `src/main/java/com/xiaomi/job/JobScheduler.java` | 每 60 秒执行一次的定时任务，M0 只记录执行时间 |
| `src/main/java/com/xiaomi/model/ApiResponse.java` | 统一响应体 |
| `docs/api-snapshot.md` | API 快照（M8），含前端页面与调用关系、架构与迁移节 |
| `src/main/webapp/index.html` | 登录页（液态玻璃 + 粒子 + 透镜动效，与看板同一套视觉） |
| `src/main/webapp/board.html` | 工单看板：泳道、筛选、详情抽屉（派单建议、状态流转、备件预留/领用/释放）、卡片拖拽流转、指标看板视图（含管理员「仿真对比」面板）、walk-in 建单；数据来自 `/api/v1` |
| `src/main/webapp/my.html` | 顾客端：我的工单与预约、进度时间线（状态/预计完成/SLA）、评价、预约（时段网格 + 缺件提示）；与看板同一套液态玻璃视觉 |
| `src/main/webapp/assets/api.js` | 前端接口封装（同源 Cookie + `X-CSRF-Token`） |
| `src/main/webapp/assets/bg-liquid-glass.mp4` | 背景视频（H.264，8 秒循环，页面静音播放） |
| `prototype/` | 前端原型样张（静态 HTML）；看板页由样张 A 改造而来 |
| `DESIGN.md` | 设计规范（Linear） |

## 约定

- 包名 `com.xiaomi`，下面分 `web`、`service`、`dao`、`model`、`infra`、`dispatch`、`sla`、`job`、`simulation`；`service`、`dao`、`dispatch`、`sla`、`simulation` 不依赖 Servlet API。`service`、`dao` 按需求规格 §9.2 写成“接口 + 实现”：接口 `XxxService`/`XxxDao`，实现 `XxxServiceImpl`/`XxxDaoImpl`。
- 接口前缀 `/api/v1`；响应统一为 `{ "code": 0, "message": "ok", "data": ... }`。
- 写操作（POST/PUT/DELETE）要带 `X-CSRF-Token` 头，token 从登录响应或 `/me` 里取。
- 时间用 ISO 8601，时区 `Asia/Shanghai`。
- 一个里程碑一个 commit。
- 测试：`mvn test`（单测 + 仿真纯函数测试 + ArchUnit 架构规则 + 源码一致性冒烟，均不连库）；`AppointmentConcurrencyTest` 会连本机 MySQL，用完自动清理回基线。
- M8 架构规则：`mvn -o test -Dtest=ArchitectureTest`（`archunit-junit5:1.3.0` 为 test 范围依赖，不进 war；本机 Maven 本地仓库是 settings.xml 里的 `D://JavaWeb//maven//repository`）。
- 演示脚本（规格 §16）：先部署好 war、灌好 seed，再 `python src/main/webapp/demos/demo_section16.py`（默认 `http://127.0.0.1:8888/mi-service-desk`）。脚本会创建一条预约、一个工单、一条评价并走完流转；跑前用 `mysqldump` 备份，跑后恢复。
- 仿真结论只在「本仿真配置、相对所选基线」下成立（规格 §11.6），全部为合成数据，报告与 CSV/MD 均标注「模拟数据」。

## 注意

- `db.properties` 里写了本机 root 密码。推到公开仓库前清空 `db.password`，改用环境变量 `DB_PASSWORD`。
- 需求规定不写 JSP，IDEA 模板的 `index.jsp` 已删除。
