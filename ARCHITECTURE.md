# FluxCore 架构设计 V0.4

## 功能架构
接入层：Gateway、OAuth 2.0/OIDC 认证中心。业务层：用户、商品、购物车、库存、订单、支付、营销七域。基础能力层：消息、缓存、注册配置、事务、搜索。治理层：监控、追踪、故障演练、AI 运维。

## 双前端与交易入口（目标设计）

当前工程包含 9 个 Java 应用、3 个依赖管理或公共模块以及 2 个独立 Web 入口。双端认证、商品、库存、人员、本人地址与购物车已接通，支持普通下单、预占、超时释放、主动取消及模拟支付后确认库存，尚未接入真实支付和履约。Java 应用继续使用 Maven，每个前端独立使用 pnpm。两个客户端共享响应格式和追踪约定，分别维护业务接口契约，禁止互相引入应用实现。详见 [Admin 与 Mall API 边界规范](doc/api/README.md)及[后台人员接口设计](doc/api/admin.md)。

| 入口 | OAuth 公共客户端 | API 范围 | 数据边界 |
| --- | --- | --- | --- |
| 商城 `fluxcore-mall` · 5173 | `fluxcore-mall-web` | `/api/mall/**` | 公开商品查询，登录后操作本人的购物车、地址与订单 |
| 后台 `fluxcore-admin` · 5174 | `fluxcore-admin-web` | `/api/admin/**` | 商品维护、库存和订单查询按角色及数据范围授权 |

浏览器向认证中心发起授权码 + PKCE 流程，两个客户端分别登记回调白名单。业务 API 统一经过网关，外部不开放 `/internal/**`。资源服务验证令牌、权限及数据归属。查询 ES 时也按服务端推导的用户范围过滤，不能仅靠菜单隐藏或请求中的用户编号。跨端令牌和越权访问必须拒绝。

```mermaid
flowchart LR
    M[商城] --> A[认证中心]
    D[管理后台] --> A
    M --> G[网关]
    D --> G
    G --> U[用户与地址]
    G --> P[商品]
    G --> C[购物车]
    G --> K[营销]
    G --> O[订单]
    G --> B[模拟支付]
    G --> I[库存]
    O <--> Q[RocketMQ]
    I <--> Q
    B --> Q
    P --> Q
    Q --> E[ES 查询投影]
    P --> E
    O --> E
```

商城选择 SKU → 购物车记录购买意向 → 结算时服务端核对归属、商品价格和资格 → 订单保存交易快照 → 异步预占库存与支付确认 → 后台按订单号复核。直接购买可跳过购物车。购物车不锁库存，不决定成交价，订单提交失败应保留所选项。

`fluxcore-cart` 负责按用户隔离的 SKU、数量和选中状态，独占 MySQL 库 fluxcore_cart，监听 18088。写入检查整车版本并锁定本人车头，空车保留版本。Cart 向 User 核实本人，向 Product 查询当前可见商品。暂不使用 Redis 或自动清理。收货地址归 User 管理。商品与订单服务分别负责各自的搜索接口，先支持基础查询，再引入 ES。交易判断始终读取权威数据。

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
