# initialize-project 首轮代码评审与验收

2026-12-18 · 结论为通过 v1 工程骨架验收，可进入归档。未发现阻塞本次范围的缺陷。

## 评审范围

对照 [设计确认记录](design-confirmation.md)、五份增量规格和 [任务清单](tasks.md)，核对规划提交 `66da303` 之后的骨架提交 `7cccbd9` 及当前未提交的公共组件、测试和构建配置。8 份确认材料 SHA-256 均与 v1 一致。工作日报不属于工程变更，未对其执行暂存或编辑。

## 按场景核验

| 场景 | 本轮证据 | 结论 |
| --- | --- | --- |
| AC-001 聚合构建 | 12 个 Maven 项目构建成功。检查归档格式，八个应用含 BOOT-INF，common 与预留 Starter 为普通 JAR，另有独立 BOM。 | 通过 |
| AC-002 工具链 | JDK 23.0.2 的 validate 在编译前退出 1 并提示 JDK 25，25.0.2 退出 0。有效 POM 中 Java 模块 release 均为 25。 | 通过 |
| AC-003 版本 | 检查 12 份有效模型，Boot 3.5.11、Cloud Commons 4.3.1、Gateway 4.3.3、Alibaba 预览版、MyBatis-Plus 3.5.16、Connector/J 8.0.33、RocketMQ client 与 ACL 5.3.1 的管理版本符合 [矩阵](version-matrix.md)。运行依赖与候选版本分开核对。 | 通过 |
| AC-004 独立启动 | 核对包内服务名和 18080–18087 默认端口。覆盖端口逐个启动八个 JAR，每次停止 MVC 服务后复查网关。 | 通过 |
| AC-005 健康检查 | 八个应用在回环地址均返回 HTTP 200，JSON 仅含 status=UP。两套 HTTP 契约测试确认未包装 Actuator。 | 通过 |
| AC-006 外部设施 | 六个容器均运行。五类外部检查独立执行，见下表。 | 通过 |
| AC-007 模块边界 | 运行时依赖树内项目间仅指向 common，未见跨应用实现依赖或共享实体。核验网关没有 MVC 依赖，七个 MVC 应用没有 WebFlux 依赖。 | 通过 |
| AC-008 请求追踪 | FoundationTest 覆盖标识边界。两套 WebContractTest 各验证连续请求和 12 个并发请求的响应与日志，MvcTraceFilterTest 验证异常退出后恢复 MDC。 | 通过 |
| AC-009 响应与异常 | 两个 Web 栈验证 200、400、500 和四字段响应。GatewayTraceFilterTest 模拟下游，响应未二次包装。生产 JAR 未包含示例控制器。 | 通过 |
| AC-010 消息信封 | FoundationTest 验证八字段 JSON 往返、UTC 时间、独立版本和缺失 eventId 时拒绝。 | 通过 |
| AC-011 私有配置 | 检查忽略规则、Git 跟踪及暂存内容、未忽略源码、构建日志和测试报告。未发现本机 .env 中的凭据值，未跟踪 .env、.fluxcore 或 target 输出。 | 通过 |
| AC-012 首次验证 | Maven 3.9.9 使用新建的空本地仓库和独立空 settings，clean verify 耗时 45.716 秒。16 项测试，失败、错误、跳过均为 0。 | 通过 |
| AC-013 端口冲突 | auth 使用测试网关已绑定端口时非零退出，日志包含冲突端口，原网关仍为 UP。 | 通过 |
| AC-014 认证隔离 | ES 匿名请求返回 401，认证请求返回 200。此后 Nacos、MySQL、Redis、RocketMQ 检查均继续执行。 | 通过 |

## 本地设施实测

| 组件 | 只读验证结果 |
| --- | --- |
| MySQL | 使用 Nacos 专用账号查询，返回 8.4.13、nacos_config 和常量 1。 |
| Redis | 带凭据 PING 返回 PONG，移除测试进程认证变量后返回 NOAUTH。 |
| RocketMQ | NameServer 返回已激活的 fluxcore-broker，授权 brokerStatus 返回 V5_3_2，未授权身份返回 No acl config。 |
| Nacos | 登录 HTTP 200，返回令牌且具有管理员角色。外部 MySQL 库包含 10 张表及 nacos 的 ROLE_ADMIN 记录。 |
| Elasticsearch | 认证后集群 green，未分配分片 0。未修改索引或集群设置。 |

## 复核与回滚

在根目录执行以下检查。首次构建需访问 Maven Central，服务检查使用临时端口。外部检查另见[管理手册](../../../doc/local-infrastructure.md)。

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
mvn -Dmaven.repo.local="$(mktemp -d)" clean verify
mvn help:effective-pom -Doutput="$PWD/target/effective.xml" dependency:tree -Dscope=runtime
python3 scripts/check-services.py
docker compose config --quiet
docker compose ps -a
openspec validate initialize-project --strict
```

补充证据见[工程骨架验证](scaffold-verification.md)及[公共组件验证](foundation-verification.md)。未通过本轮验收的事项数量为 0，未创建缺陷修复任务。

- Maven 通过 build-helper 添加共享源码目录。本轮核验 Maven 编译和 JAR 启动，未验证 IDEA 多模块导入与调试。
- 网关测试使用模拟下游。真实路由、MQ 投递、业务数据库事务、服务注册与认证流程均不在本次范围内。
- 如需回退公共组件，按差异一起撤回适配源码、模块导入、POM、公共类和相关测试，恢复任务状态。保留现有数据卷、私有配置和日报。
- 正式归档前确保当前工作区的全部实现和测试均纳入交付。归档需同步五份新增主规格，保留本报告与确认快照，提交和推送另行执行。
