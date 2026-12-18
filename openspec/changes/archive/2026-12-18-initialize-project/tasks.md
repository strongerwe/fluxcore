# initialize-project 实施清单

依据 [v1 确认记录](design-confirmation.md) 和 [验收场景](design.md#验收场景)。实施或恢复前先核对快照和规格清单。验证通过后勾选，记录命令、环境、结果与证据路径，受阻项保持开放。

[Task 10 验证记录](scaffold-verification.md)覆盖骨架阶段。后续改动涉及已验收项时需重新验证。

[Task 11 验证记录](foundation-verification.md)覆盖公共契约、运行栈适配与启动回归。

## 1. 父工程与版本管理

- [x] 1.1 [根工程、dependencies] [AC-001, AC-003] 建立 io.fluxcore 聚合父 POM 和独立 BOM，按 Boot、Cloud、Alibaba 顺序导入。用空 Maven 本地仓库执行 validate，确认无需预装项目构件且无模型循环。
- [x] 1.2 [根工程] [AC-002] 配置 UTF-8、Enforcer、release 25 和插件版本。用 JDK 23 与 25 分别执行 mvn -v 和 validate，验证前者在编译前被拒且提示版本，后者通过。
- [x] 1.3 [dependencies] [AC-003] 按确认矩阵管理 MyBatis-Plus 和 Connector/J 显式版本，检查 effective-pom 中驱动为 8.0.33，保留 Alibaba 预览版和 RocketMQ 客户端候选版本，记录覆盖来源。

## 2. 公共库与消息契约

- [x] 2.1 [common] [AC-007, AC-009] 定义响应和错误契约。通过序列化测试核对 code、message、data、traceId，检查依赖树无 Web 栈、应用模块或中间件客户端。
- [x] 2.2 [common] [AC-008] 实现追踪标识生成与校验。覆盖有效输入、空值、非法字符及 64/65 字符边界，验证无效输入生成新标识。
- [x] 2.3 [common] [AC-010] 定义八字段消息信封，使用 UTC 时间。离线测试 JSON 往返、聚合与契约版本独立、缺少 eventId 时拒绝。
- [x] 2.4 [reliable-message-starter] [AC-001, AC-007] 建立普通 JAR 骨架。检查依赖方向和 JAR 内容，无自动装配、生产者或消费者。

## 3. 应用启动与运行栈

- [x] 3.1 [gateway] [AC-004, AC-005] 建立 WebFlux 网关入口，默认 18080。验证无 MVC 依赖、无业务路由、无外部凭据也能启动并返回健康状态。
- [x] 3.2 [auth、user、product、inventory、order、payment、marketing] [AC-004, AC-005] 建立七个 MVC 应用，端口依次为 18081 至 18087。逐个核对应用名、可执行入口、端口覆盖和不依赖外部服务的启动配置。
- [x] 3.3 [MVC 应用、gateway] [AC-008] 分别接入 MDC 清理与 Reactor Context 传播。连续及并发请求验证日志和响应头一致，缺失标识时不复用前一请求的值。
- [x] 3.4 [MVC 应用、gateway] [AC-009, AC-005] 仅在测试中注册示例端点，验证 200、400、500 响应及异常脱敏，确保健康端点保留原格式，网关不重复包装下游响应。

## 4. 构建与回归验证

- [x] 4.1 [全工程] [AC-001, AC-007] 从根目录运行 mvn clean package，核对 11 个子模块、八个可执行 JAR 和两个普通 JAR。检查模块图和源码引用，无环、跨应用实现依赖或共享业务实体。
- [x] 4.2 [全工程] [AC-002, AC-003] 对照版本矩阵检查各模块 effective-pom、dependency:tree 和编译参数，记录实际解析路径及偏差，区分未引入的候选依赖。
- [x] 4.3 [八个应用] [AC-004, AC-005] 分别运行打包产物并覆盖端口，检查 GET /actuator/health 为 200 和 UP 且不暴露详情。并行启动两个实例，停止其中一个后复查另一个。
- [x] 4.4 [启动测试] [AC-013] 使用测试进程临时占用端口，验证第二实例非零退出、日志指出端口且原进程仍可用。仅清理本轮测试进程。
- [x] 4.5 [本地基础设施] [AC-006, AC-014] 按管理手册分别核验 MySQL 查询、Redis PONG、RocketMQ 注册与 ACL、Nacos 登录及外部库、ES 集群状态。验证 ES 匿名请求返回 401，单项异常不阻断其余检查。
- [x] 4.6 [根工程] [AC-012] 使用 JDK 25 和全新临时仓库执行 `mvn -Dmaven.repo.local="$(mktemp -d)" clean verify`，不传中间件凭据、不跳过测试。保存退出码、模块摘要、测试数及跳过原因，连接实测另列。
- [x] 4.7 [文档与配置] [AC-011, AC-004] 更新构建运行说明和忽略规则，核对本地配置、Git 跟踪及暂存内容、日志和验证报告，确认无明文凭据、私有文件和构建产物进入版本库。

## 5. 代码评审与验收

- [x] 5.1 [全变更] [AC-001 至 AC-014] 对照 v1 确认版及实际差异，在 review.md 逐项关联验收证据，列出问题编号、未验证项、影响和回滚方式。发现问题时追加修复、回归、复审任务，保留历次报告。
