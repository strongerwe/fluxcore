# FluxCore 架构设计 V0.3

## 功能架构
接入层：Gateway、OAuth 2.0/OIDC 认证中心。业务层：用户、商品、库存、订单、支付、营销六域。基础能力层：消息、缓存、注册配置、事务、搜索。治理层：监控、追踪、故障演练、AI 运维。

## 技术选型

工程名 `fluxcore`，Java 根包和 Maven GroupId 为 `io.fluxcore`，模块名采用 `fluxcore-<职责>`。

| 组件 | 计划版本 |
| --- | --- |
| Java | 25 |
| Spring Boot | 3.5.11 |
| Spring Cloud | 2025.0.1 |
| Spring Cloud Alibaba | 2025.0.0.0-preview |
| com.baomidou:mybatis-plus-spring-boot3-starter | 3.5.16 |
| com.mysql:mysql-connector-j | 8.0.33 |
| MySQL Server | 8.4 |

以上组合待构建和集成验证。保留 Alibaba 预览版，切换正式版需单独评审。

已确认：Java 25、MyBatis-Plus、RocketMQ 5.x、Docker Compose、HTTP Service Client + RestClient、Spring Data Redis/Lettuce + Redisson、Elasticsearch/CQRS、OAuth 2.0。
网关采用 Spring Cloud Gateway。待验证组件包括 Nacos、Sentinel、Spring Security/Authorization Server、Spring AI、OpenTelemetry、Prometheus、Grafana、JMeter。具体版本及集成兼容性待验证，禁止盲选最新版。Kubernetes 后置。

## 领域边界
各域拥有自己的表和数据库访问权限；禁止跨域直改、共享实体及跨库事务。开发环境可共享 MySQL 实例但逻辑库隔离。
订单负责交易快照及 Saga 协调；库存负责预占、确认和释放；支付负责支付单、退款、回调和对账；营销负责活动及资格；商品负责 SKU 和价格；用户负责身份资料。

## 异步交易
订单本地事务创建订单及 Outbox → RocketMQ → 库存预占 → 成功/失败事件 → 待支付/关闭 → 支付成功事件 → 库存确认 → 交易收敛。超时关闭与支付竞争必须通过状态条件更新和补偿处理；晚到支付须对账并退款或按明确规则处理。支付成功与库存确认分开记录，不把已支付等同于履约完成。
订单状态：创建中、待支付、已支付、已关闭、退款中、已退款；支付及库存独立状态机。必要查询才使用同步 HTTP。

## 可靠消息 Starter
统一信封：eventId、eventType、aggregateId、aggregateVersion、occurredAt、traceId、schemaVersion、payload；命令与事件明确区分。Outbox 与业务写入同事务；投递至少一次，消费去重记录与业务变更同事务；重试退避、死信、重放、乱序防护、监控和对账。Saga 管业务补偿，Starter 管可靠传输。RocketMQ 原生事务消息及 Seata AT/TCC 为独立对比实验。

## 搜索与安全
MySQL 为权威源，RocketMQ 事件投影至 ES；商品全文检索、订单 CQRS 查询必做。版本控制防旧事件覆盖；索引重建与别名切换；日志检索后置，向量检索选做。
OAuth 授权码+PKCE、客户端凭证、OIDC、JWT 验签、资源服务授权；密钥轮换、撤销及权限变化专项研究。消息消费者不信任任意身份字段。

## 治理与 AI
动态限流、熔断、隔离、超时、灰度及恢复；故障注入仅限隔离实验环境。Agent 通过 MCP 只读查询日志、指标、追踪，输出证据及建议；写操作默认禁止。Harness 管工具权限、状态、预算、审计和评估。

## 架构演进
V1 业务闭环；V2 可靠性、并发、搜索和治理；V3 AI 运维。以上为设计基线，具体状态转换、接口、版本矩阵和容量目标待评审。
