# 工作日报 (Daily work report)

> 在完成每天的工作任务时在此处生成对应的工作日志，如若存在没有完成的工作项或次日需要关注的注意事项需要列到次日的工作待办中

## 2026-12-18 · Day 1 工程初始化

[个人技术学习笔记与 5 道模拟面试题](doc/study/2026-12-18.md)

**今日结论**　FluxCore 已能从空 Maven 缓存构建，八个应用可独立启动。首个变更 `initialize-project` 已验收、归档并推送至 `0.0.1-SNAPSHOT`，工程提交截至 `37f6880`。本次验证覆盖工程骨架和公共契约，真实认证、路由和交易流程仍待开发。

### 交付与验收

| 工作项 | 实际结果 | 证据 |
| --- | --- | --- |
| 工程结构 | 根工程聚合 11 个子模块，包括独立 BOM、两个普通库和八个应用。JDK 25.0.2、Maven 3.9.9 | [工程骨架验证](openspec/changes/archive/2026-12-18-initialize-project/scaffold-verification.md) |
| 本地环境 | 六个容器承载五类中间件。MySQL 查询、Redis 认证、RocketMQ 注册与 ACL、Nacos 登录与外部库、ES 集群健康均通过 | [环境管理手册](doc/local-infrastructure.md) |
| 公共组件 | 统一响应与错误码、TraceId、异常脱敏和八字段消息信封。公共库无外部运行时依赖 | [公共组件验证](openspec/changes/archive/2026-12-18-initialize-project/foundation-verification.md) |
| 最终构建 | 空缓存执行 `mvn clean verify` 用时 45.716 秒。16 项测试全部通过，失败、错误、跳过均为 0。八个 JAR 的健康检查另行通过 | [验收报告](openspec/changes/archive/2026-12-18-initialize-project/review.md) |
| 规范与协作 | 完成 19 项实施任务、14 个验收场景，归档为 5 份主规格，严格校验全部通过 | [主规格](openspec/specs/) · [工作流](doc/FluxCore-OpenSpec工作流说明.md) · [快捷指令](doc/Fluxcore-Agent操作快捷指令.md) |

### 技术复盘

**1. 检查 Maven 实际使用的 JDK。** 终端 `java -version` 显示 25，但 Homebrew Maven 在未设置 `JAVA_HOME` 时使用 23。交互终端配置生效后，自动化命令仍需显式指定 JDK。根 POM 增加 Enforcer 后，JDK 23 在 validate 阶段退出 1，JDK 25 通过。以后先看 `mvn -v`，再排查编译器或依赖。

**2. 用最终解析结果评审版本。** Boot 3.5.11 默认管理 Connector/J 9.6.0，项目 BOM 显式保留 8.0.33，并已连通 MySQL 8.4.13。Alibaba BOM 将 RocketMQ 客户端和 ACL 解析为 5.3.1，Broker 为 5.3.2。授权状态查询已通过，消息收发、重试和重复消费仍需专项实验。版本调整前对照 `help:effective-pom`、`dependency:tree` 和[版本验证记录](openspec/changes/archive/2026-12-18-initialize-project/version-matrix.md)。

**3. 先排查容器进程权限，再考虑重建。** Redis 首次启动无法读取配置文件，修正配置文件属主后恢复。RocketMQ Broker 无法写入新卷，按容器运行用户设置卷目录属主后成功注册。两次修复均保留数据卷。今后先查日志、运行用户和挂载路径，避免误删已有数据。

**4. 分别验证线程上下文和响应式上下文。** 在接入过滤器前，MVC 和网关的测试都暴露了追踪头缺失。MVC 在 finally 中恢复 MDC，网关用 Reactor Context 传递标识。两套运行栈各发起 12 个并发请求，响应头、响应体与日志标识一致。后续接入真实路由时仍要核对下游收到的标识。

**5. 区分服务就绪与外部依赖可用。** [启动检查脚本](scripts/check-services.py)验证应用可独立启动，并模拟端口冲突。第二个实例退出后，原网关仍返回 UP。另行检查 ES 时匿名请求返回 401，认证请求返回 200 且集群为 green。后续故障排查应分别记录应用状态、认证结果和业务请求结果。

### IDEA 后端调试验证

2026-12-18 提前完成 Day 2 的开发环境验证。在 IDEA 中以 Debug 模式分别启动两个 Spring Boot 配置，启动日志均显示 Java 25.0.2。向各自的 `/actuator/health` 发送带 `X-Trace-Id` 的 GET 请求，在过滤器日志行设置仅暂停当前线程的一次性断点。

| IDEA 配置 | 端口 | 断点与栈顶方法 | 局部变量 id |
| --- | ---: | --- | --- |
| GatewayApplication | 18080 | [GatewayTraceFilter.filter](fluxcore-gateway/src/main/java/io/fluxcore/gateway/GatewayTraceFilter.java#L40) | `idea-day1-gateway` |
| AuthApplication | 18081 | [MvcTraceFilter.doFilterInternal](adapters/mvc/src/main/java/io/fluxcore/mvc/MvcTraceFilter.java#L47) | `idea-day1-auth` |

两次均观察到目标线程暂停，另一个服务保持运行。恢复后原请求完成，后续请求使用新的标识。两个服务各验证断点前、断点命中并恢复、恢复后三次请求，合计 6 次均返回 HTTP 200 和 `{"status":"UP"}`，响应头仅有一个追踪标识，与请求及日志一致。共享 MVC 源码断点生效，临时断点已清除。本次为分别直连两个服务，未验证网关转发或真实认证。

### 2026-12-19 · Day 2 建议待办

Day 1 验收范围内无未完成项。以下顺序依据[第一周路线图](ROADMAP.md)拟定，待评审后实施。

- [x] **验证 IDEA 开发环境（12 月 18 日提前完成）。** 用 JDK 25 导入 Maven 工程，检查共享适配源码是否被正确识别。分别启动 Gateway 和一个 MVC 应用，验证健康端点及断点调试。
- [ ] **准备认证授权变更提案。** 明确认证中心、网关、资源服务的职责，设计授权码 + PKCE 流程。验收场景至少覆盖合法访问、无令牌返回 401、权限不足返回 403。
- [ ] **规划真实调用链验证。** 选定一个受保护的测试资源，明确网关路由、下游 TraceId 透传及 Nacos 注册发现的验证方式，保留现有独立启动能力。
- [ ] **梳理基础交易模型。** 列出订单、库存、支付各自拥有的数据、状态与事件边界。把 RocketMQ 版本对比和消费幂等实验纳入后续消息变更，不与认证实现混在同一提案中。
