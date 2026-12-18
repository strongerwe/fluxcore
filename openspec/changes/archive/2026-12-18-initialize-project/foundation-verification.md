# Task 11 公共组件验证记录

2026-12-18，JDK 25.0.2、Maven 3.9.9。沿用已确认的 11 个子模块。Maven 使用临时空 settings 完成依赖下载后离线验证。

| 任务与场景 | 实现位置 | 验证结果 |
| --- | --- | --- |
| 2.1、2.2、2.3 · AC-007 至 AC-010 | fluxcore-common | 4 项通过。覆盖四字段响应、空 data、追踪头边界和非法输入、八字段信封 JSON 往返、缺失 eventId 拒绝。运行时依赖树只有本模块。 |
| 3.3 · AC-008 | adapters/mvc、fluxcore-gateway | MVC 使用 MDC，异常退出时恢复原上下文。网关将标识写入 Reactor Context 和下游请求头。两套运行栈均验证连续请求、非法头替换、12 个并发请求及日志一致性。 |
| 3.4 · AC-009、AC-005 | adapters/web、auth 和 gateway 的测试源码 | 真实本机 HTTP 请求验证 200、400、500 及错误脱敏，健康响应维持原结构。网关模拟下游写入原始 JSON，验证响应透传且只有一个追踪头。 |

## 构建与运行

- 适配器接入前，认证服务与网关各 3 个初始 HTTP 测试缺少追踪头。接入并扩充后，`mvn -o clean verify` 成功，公共库 4 项、认证服务 6 项、网关 6 项，共 16 项，失败、错误、跳过均为 0。
- `mvn -o -pl fluxcore-common dependency:tree -Dscope=runtime` 核实公共库无运行时外部依赖。Jackson 与 JUnit 在该模块仅用于测试。
- `python3 scripts/check-services.py` 验证八个 JAR 独立启动、HTTP 200 与 UP、端口冲突隔离。检查八个 JAR 均含各自适配器且没有测试控制器。检查后进程已停止。
- 构建助手插件按应用编译共享源码。七个 MVC 应用共用 Servlet 过滤器，网关排除该目录。统一异常处理只作用于 REST 控制器。正常响应由控制器显式使用 ApiResponse.success，避免重复包装代理或 Actuator 响应。
- 本轮未运行真实业务路由、MQ 收发或外部中间件验收。复测需先下载新增的 Maven 插件和测试依赖。回退时撤销本轮公共组件、适配目录、应用导入、POM 与测试的改动，恢复对应任务状态，保留既有骨架和数据卷。
