# FluxCore 架构设计 V0.5

## 功能架构
接入层：Gateway、OAuth 2.0/OIDC 认证中心。业务层：用户、商品、购物车、库存、订单、支付、营销七域。基础能力层：消息、缓存、注册配置、事务、搜索。治理层：监控、追踪、故障演练、AI 运维。

## 双前端与交易入口（2026-12-21）

当前工程包含 9 个 Java 应用、3 个依赖管理或公共模块以及 2 个独立 Web 入口。双端认证、商品、库存、人员、本人地址与购物车已接通，支持普通下单、预占、超时释放、主动取消、模拟支付后确认库存、单件秒杀和全场满减券，可按环境启用整单模拟发货和本人确认收货，尚未接入真实支付和物流。Java 应用继续使用 Maven，每个前端独立使用 pnpm。两个客户端共享响应格式和追踪约定，分别维护业务接口契约，禁止互相引入应用实现。详见 [Admin 与 Mall API 边界规范](doc/api/README.md)及[后台人员接口设计](doc/api/admin.md)。

| 入口 | OAuth 公共客户端 | API 范围 | 数据边界 |
| --- | --- | --- | --- |
| 商城 `fluxcore-mall` · 5173 | `fluxcore-mall-web` | `/api/mall/**` | 公开商品查询，登录后操作本人的购物车、地址、订单及营销权益 |
| 后台 `fluxcore-admin` · 5174 | `fluxcore-admin-web` | `/api/admin/**` | 人员、商品、库存、订单、支付记录及营销活动按权限访问 |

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
    B <--> Q
    K <--> Q
    K --> R[Redis 资格预扣]
    O -->|试算与复核| K
    P -.商品事件规划.-> Q
    Q -.第 5 周规划.-> E[ES 查询投影]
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

上述版本按工程基线记录。JDK 25 全工程构建已通过，MySQL 8.4 已用于隔离回归。保留 Alibaba 预览版，切换正式版需单独评审。

已确认：Java 25、MyBatis-Plus、RocketMQ 5.x、Docker Compose、HTTP Service Client + RestClient、Spring Data Redis/Lettuce + Redisson、Elasticsearch/CQRS、OAuth 2.0。
网关采用 Spring Cloud Gateway。Spring Security 与授权服务器已用于双端登录，Nacos 已用于本地可选服务发现。Sentinel、Spring AI、OpenTelemetry、Prometheus、Grafana 和 JMeter 的后续接入以专项评审为准。Kubernetes 后置。

## 领域边界
各域拥有自己的表和数据库访问权限；禁止跨域直改、共享实体及跨库事务。开发环境可共享 MySQL 实例但逻辑库隔离。
订单负责交易快照与 Saga 协调，库存负责预占、确认和释放，支付负责模拟流水和结果事件，营销负责活动、领取、权益锁定及核销。商品维护 SKU 和价格，用户管理身份资料和地址。订单服务在同库保留发货和签收事实，履约状态独立于交易状态，签收后交易仍为 PAID。真实扣款、退款和物流不在当前交付范围。

User、Product、Inventory 的 5 个 Mapper 继承本域实体对应的 BaseMapper。通用操作使用内置方法和 Lambda 条件，自定义查询、行锁与版本写入使用同名 XML。普通账号读取排除密码散列。其他域已有 JDBC 操作仍保留。详见[持久层验收](openspec/changes/archive/2026-12-21-adopt-mybatis-plus-mappers/review.md)。

## 异步交易

1. Order 核对本人地址、SKU、数量、金额和可选权益，提交时复核。订单、金额快照和待发命令在同一事务落库。返回 202 后按原预览或订单号查询进度。
2. 普通订单预占库存成功后进入待支付。有优惠的订单还要收到权益锁定成功回执。两种回执允许乱序，任一侧失败都要补偿已占资源。无优惠订单不依赖 Marketing。
3. 模拟支付通过命令触发。Payment 幂等入账并发出结果，Order 记录支付事实，再分别驱动库存确认和权益核销。后台应分别核对 PAID、CONFIRMED 和适用的 REDEEMED。
4. 主动取消或未付超时进入关闭流程，待相关资源释放或拒绝后关闭。过期权益不再可用。关闭过程中或关闭后到账标记 REVIEW 并记录 LATE_PAYMENT，保留关闭状态，交由对账处理。

[订单与支付验证](openspec/changes/archive/2026-12-21-complete-order-flow/review.md) · [故障与对账实验](openspec/changes/archive/2026-12-21-verify-trade-reliability/review.md)

## 营销准入与发放

Admin 从营销中心维护秒杀和优惠券，读写分别授权。Mall 负责活动浏览、领取查询和结算选用。Redis 负责原子预扣，MySQL 通过活动条件更新和每人每活动唯一键记录受理，Outbox 经 RocketMQ 驱动异步发放。处理中名额计入占用。Redis 预扣耗尽但数据库尚未确认时，返回 CLAIM_UNKNOWN，买家先查询本人记录。恢复时使用 epoch 隔离旧预扣。

单件秒杀发放限时购买资格，成交仍需预占共享库存。全场满减券用于普通直购或购物车，一单最多一种优惠。权益绑定具体订单，迟到的释放不能解开新订单的锁。详见[营销验收与压力数据](openspec/changes/archive/2026-12-21-add-marketing-center/review.md)。

## 可靠消息 Starter
统一信封：eventId、eventType、aggregateId、aggregateVersion、occurredAt、traceId、schemaVersion、payload；命令与事件明确区分。Outbox 与业务写入同事务；投递至少一次，消费去重记录与业务变更同事务；重试退避、死信、重放、乱序防护、监控和对账。Saga 管业务补偿，Starter 管可靠传输。RocketMQ 原生事务消息及 Seata AT/TCC 为独立对比实验。

## 搜索与安全
当前以 MySQL 为权威源，商品名称和订单号查询已可用。第 5 周计划由 RocketMQ 事件构建 ES 投影，用于商品全文检索和订单 CQRS 查询。版本控制防旧事件覆盖；索引重建与别名切换；日志检索后置，向量检索选做。
OAuth 授权码+PKCE、客户端凭证、OIDC、JWT 验签、资源服务授权；密钥轮换、撤销及权限变化专项研究。消息消费者不信任任意身份字段。

## 治理与 AI
动态限流、熔断、隔离、超时、灰度及恢复；故障注入仅限隔离实验环境。Agent 通过 MCP 只读查询日志、指标、追踪，输出证据及建议；写操作默认禁止。Harness 管工具权限、状态、预算、审计和评估。

## 架构演进
V1 业务闭环；V2 可靠性、并发、搜索和治理；V3 AI 运维。以上为设计基线，具体状态转换、接口、版本矩阵和容量目标待评审。
