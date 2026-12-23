# 迁移说明：从 Servlet 到 Spring Boot（规格 §9.8 / G7）

> 结论先行：核心逻辑（`service` / `dao` / `dispatch` / `sla` / `simulation`）已经用 ArchUnit 规则锁定
> **不依赖 Servlet API、不依赖 `com.xiaomi.web`**（见 `src/test/java/com/xiaomi/ArchitectureTest.java`，`mvn -o test -Dtest=ArchitectureTest`）。
> 迁移时只需要重写 `web` 接入层和 `job` 的调度装配，核心代码与 API 契约不动；**`docs/api-snapshot.md` 是迁移回归基线**。

## 1. 当前分层与依赖方向（ArchUnit 已断言）

```
com.xiaomi.web        （20 类）Servlet / Filter / Listener；唯一允许出现 jakarta.servlet 的地方
com.xiaomi.service    （19 类）XxxService 接口 + XxxServiceImpl 业务（9 组）+ ApiException
com.xiaomi.dao        （24 类）XxxDao 接口 + XxxDaoImpl JDBC（12 组，一一配对）
com.xiaomi.dispatch   （2 类） DispatchScorer、QueueRanker 纯函数（评分、排队）
com.xiaomi.sla        （1 类） BusinessCalendar 纯函数（营业时间累计/差值）
com.xiaomi.simulation （7 类） 仿真：SimulationEngine/Strategy/SimulationConfig/SimulationResult/BusinessClock/SimulationService(+Impl)
com.xiaomi.job        （1 类） JobScheduler：单线程守护调度器，每 60 秒调 slaService.scan()
com.xiaomi.model      （29 类）record / enum 数据载体
com.xiaomi.infra      （6 类） Config、DataSourceFactory(Hikari)、Json(Jackson ObjectMapper)、PasswordHasher、Times、Tx
```

- `service`/`dao`/`dispatch`/`sla`/`simulation` 不依赖 `jakarta.servlet`（G7）；`dao` 不依赖 `service`。
- `simulation` 只依赖 `model`、`DispatchScorer`/`QueueRanker`、`BusinessCalendar` 与共享的 `service.ApiException`，不碰 dao/web/infra。
- 已知小耦合（迁移时可选收拢，不阻塞）：`web` 层有 5 个类直接 `new *DaoImpl` / 使用 `dao` 接口（`LoginServlet`、`ServiceServlet`、`SlotServlet`、`StoreServlet`、`AppContextListener` 一带；ArchUnit 测试只打印数量，不判失败）。

## 2. 迁移前已具备的前提条件（本轮代码已满足）

| 前提 | 现状 | 位置 |
|---|---|---|
| 接口化 | 9 个 `*Service` 接口 + 12 个 `*Dao` 接口，全部有对应 `*Impl`；实现类通过构造器注入 `DataSource` | `service/`、`dao/` |
| Servlet 隔离 | 核心包无 `jakarta.servlet` import（字节码 + 源码双检） | `ArchitectureTest` |
| 用户上下文 | `CurrentUser` record（id/username/displayName/role）在 service 方法签名中显式传入，不靠 ThreadLocal | `model/CurrentUser.java` |
| 配置外置 | `infra/Config` 读 `db.properties`，支持环境变量 `DB_URL/DB_USER/DB_PASSWORD` 覆盖 | `infra/Config.java` |
| 事务封装 | `infra/Tx.run(dataSource, connection -> ...)`，手动提交/回滚 | `infra/Tx.java` |
| JSON 统一 | `infra/Json.mapper()` 一处 ObjectMapper（响应统一 `ApiResponse{code,message,data}`） | `infra/Json.java`、`model/ApiResponse.java` |
| 异常映射 | service 抛 `service.ApiException(code, httpStatus, message)`，`web/ApiServlet` 统一转 JSON | `web/ApiServlet.java`、`web/JsonWriter.java` |
| 定时任务 | `job/JobScheduler` 独立类，只依赖 `SlaService` | `job/JobScheduler.java` |
| 会话/鉴权 | 仅存在于 `web/AuthFilter`、`web/LoginServlet` 等接入层 | `web/` |

## 3. 迁移步骤（每次一步，可独立验证；规格 §9.8）

1. **固化基线**：保留 `docs/api-snapshot.md`，把演示脚本 `src/main/webapp/demos/demo_section16.py`（§16 八步）作为回归脚本；记录当前 `ArchitectureTest` 全绿。
2. **新建 Boot 模块**（例如 `boot-app/`，依赖 `core` 模块或直接复用源码，pom 引入 `spring-boot-starter-web`、`spring-boot-starter-jdbc`，`mybatis` 不引入，规格 §0.3 禁）。
3. **装配原 Bean**（一个 `@Configuration`）：
   ```java
   @Bean DataSource dataSource() { return DataSourceFactory.create(new Config()); }
   @ConfigurationProperties 读 db.properties / 环境变量（替代 infra.Config 的手工读取，或直接复用）
   @Bean AppointmentService appointmentService(DataSource ds) { return new AppointmentServiceImpl(ds); }
   @Bean DispatchService dispatchService(DataSource ds) { return new DispatchServiceImpl(ds); }
   // …其余 *ServiceImpl 同理；全部按现有构造器注入
   ```
4. **重写接入层**：每个 `web/*Servlet` 对应一个 `@RestController`，路径不变（`/api/v1/...`），请求/响应体字段不变：
   - 用 `@RequestBody` 代替 `Json.mapper().readValue(request.getInputStream(), ...)`；用 `@RequestParam/@PathVariable` 代替手写解析。
   - `CurrentUser` 从会话（沿用 `HttpSession`/`Cookie`）或 Spring Security 取，作为参数传给同一个 service 方法。
   - `@RestControllerAdvice` 把 `ApiException` 转成 `{code,message,data}` + `httpStatus`（逻辑照搬 `ApiServlet`）。
   - CSRF 校验逻辑搬进 `OncePerRequestFilter` 或 Spring Security `CsrfToken` 仓库。
5. **事务**：如果 Boot 侧要改用 `@Transactional`，需把 `Tx.run(dataSource, ...)` 换成 `TransactionTemplate`/`DataSourceTransactionManager`，service 内所有写库路径逐个对拍（当前 service 方法签名接收 `Connection`，建议优先保留 `Tx.run` 以零改动迁移；`@Transactional` 作为二阶段优化）。
6. **定时任务**：`JobScheduler` 增加一个 `@Bean` 启动（`@EnableScheduling` + `@Scheduled(fixedRate = 60_000)` 调 `slaService.scan()`），或直接把 `JobScheduler` 作为 `@Bean` 注入并 `start()`；**扫描逻辑不改**。
7. **配置外置**：`application.yml` 接 `DB_URL/DB_USER/DB_PASSWORD`（与现有环境变量同名，部署脚本不改）。
8. **回归**：同一组 API 集成测试 + `demo_section16.py` 对 Boot 新端口跑通；前端 `webapp/*.html` 不改，只需改部署基址。

## 4. 会挡迁移的写法（本项目已规避）

- service 内用 `HttpSession`/`ServletContext`/`ThreadLocal`/JNDI → 已规避（`CurrentUser` 显式参数）。
- JSP → 已规避（需求明确不写 JSP，静态 HTML）。
- 静态单例持有连接池 → 已规避（`DataSource` 构造器注入，`DataSourceFactory` 仅被 `AppContextListener` 与测试调用）。
- 手写事务散落业务代码 → 已收敛为 `Tx.run`（6 个 `*ServiceImpl` 统一走它，Dao 方法接收 `Connection` 在事务内执行）。
- Jackson 无 jsr310 导致 `LocalDateTime` 序列化截断 → 已规避（DTO 里时间用 `String` 或 `OffsetDateTime` 字符串；迁移时若 Boot 带了 jsr310，可把 `SimulationReport.generatedAt` 改回 `LocalDateTime`，但需同步改 `SimulationServlet` 与前端字段解析，**非必须**）。

## 5. 迁移后必须保持不变（回归口径）

- 统一响应体 `{"code":0,"message":"ok","data":...}`；错误码 1001/1002/1003/1004/1005 与 HTTP 400/401/403/404/409 的对应关系。
- `X-CSRF-Token` 头 + `JSESSIONID` Cookie 的会话方式；除 `/api/v1/health` 与 `/api/v1/auth/login` 外都要登录。
- 所有路径、查询参数、请求/响应字段按 `docs/api-snapshot.md`（M7 版）。
- 幂等键 `Idempotency-Key`、防超卖条件更新、SLA 营业时段暂停与顺延、备件 `qty/reserved` 不为负等规则。
- 仿真接口的 `generatedAt` 字符串格式与 CSV/MD 列。
- 前端 `src/main/webapp/` 全量静态文件不依赖 Servlet 特定路径（全部走 `/api/v1`，无 JSP）。

## 6. 迁移工作量的粗估（供排期）

| 项 | 内容 | 规模 |
|---|---|---|
| 依赖/构建 | `boot-app` 模块或改造 pom；去掉 `jakarta.servlet-api`（由 starter-web 自带） | 小 |
| 装配 | `@Configuration` 约 12–15 个 `@Bean`（8 service + 少量 dao/工具） | 小到中 |
| 接入层 | 15 个 `@WebServlet`（其中 1 个基类 `ApiServlet`、1 个健康检查）→ 约 14 个 Controller + 1 Filter + 1 Advice；接口逻辑逐行照搬 | 中（最大头） |
| 定时 | 1 个 `@Scheduled` 或 `JobScheduler` Bean | 小 |
| 测试 | 现有 JUnit 单测 + `ArchitectureTest` 继续跑；新增 Boot 的 MockMvc 冒烟 | 小到中 |

## 7. 为什么不迁移也能满足 G7

G7 的要求是「`service`/`dao`/`dispatch`/`sla` 无 Servlet 依赖；接口化后可用 Spring Boot 重写接入层，API 响应不变」。
当前状态已经满足并**由 ArchUnit 自动化断言**，所以「迁移 Spring Boot」本身是后置可选项；需要时按本文第 3 节步骤做，预算以接入层为主。
