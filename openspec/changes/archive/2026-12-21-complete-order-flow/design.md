# 订单主动取消与模拟支付中心 · v1 联合评审

2026-12-21 · complete-order-flow · **待确认，尚未实施** · [提案](proposal.md) · [双端页面示意](frontend-design.md) · [数据库](database-design.md) · [事件契约](messaging.md)

## 需求与现状

目标是让买家清楚回答三个问题：订单还能否取消，模拟支付是否到账，库存是否已扣减。运营能按同一订单号独立核对三者。全程无真实资金。

现有 [OrderMessages](../../../../fluxcore-order/src/main/java/io/fluxcore/order/OrderMessages.java) 处理创建中、待支付、关闭中和已关闭，预占成功后 15 分钟到期。现有 [ReservationService](../../../../fluxcore-inventory/src/main/java/io/fluxcore/inventory/ReservationService.java) 支持 CONFIRM，但 [InventoryMessages](../../../../fluxcore-inventory/src/main/java/io/fluxcore/inventory/InventoryMessages.java) 只接受预占与释放，Order 也没有确认回执分支。[Payment](../../../../fluxcore-payment/src/main/resources/application.yaml) 监听 18086，仅有健康检查。以当前源码和[下单验收记录](../2026-12-20-add-order-checkout/review.md)为准，[早期状态规划](../../../../doc/FluxCore-交易状态与事件.md)中的退款仍属后续能力。

## 联合评审范围

| 端 | 从哪里进入 | 本版结果 |
| --- | --- | --- |
| Mall | 我的订单 → 详情，或下单成功回跳详情 | 同页取消确认、模拟收银台、进度、关闭原因和异常提示。[商城契约](mall.openapi.yaml) |
| Admin | 工作台或交易中心 → 支付记录，订单查询可联查 | 精确查单、查看流水与库存差异，无后台代付或退款。[后台契约](admin.openapi.yaml) |
| Gateway / User / Auth | 沿用 18080、18082、18081 | 按端精确路由与独立权限，Auth 登录退出页不改 |
| Order / Payment / Inventory | 18085 / 18086 / 18084 | Order 裁决交易，Payment 记录模拟到账，Inventory 独占余额。商品、购物车、地址及营销不写入 |

## 方案与取舍

建议一步确认模拟支付。买家确认后由 Order 受理，Payment 异步生成唯一支付单，进程内模拟渠道回调，Order 收到成功事实再确认库存。一个订单只有一个模拟支付号，适合练习并发和消息恢复。多渠道、换单重付、外部回调、自动退款、履约和独立对账平台均不在本版。相比同步串调，页面会短时显示处理中，但依赖中断可从持久记录恢复。

```mermaid
sequenceDiagram
    participant M as 商城
    participant O as Order
    participant P as Payment
    participant I as Inventory
    opt 买家尝试付款
        M->>O: 确认模拟支付
        O-->>M: 202 已受理
        O-->>P: StartPayment
    end
    alt 到账在截止前先赢
        P->>P: 持久模拟回调并幂等记账
        P-->>O: PaymentSucceeded
        O-->>I: ConfirmInventory
        I-->>O: InventoryConfirmed
    else 买家取消或到期先赢
        O->>O: 裁决关闭，写入释放命令
        O-->>I: ReleaseInventory
        opt 已有支付号
            O-->>P: ClosePayment
            alt 未到账
                P-->>O: PaymentClosed
            else 模拟到账已提交但消息迟到
                P-->>O: PaymentSucceeded
                Note over O,P: 保留原关闭原因和到账证据
            end
        end
        I-->>O: InventoryReleased
    end
    M->>O: GET 本人订单详情
```

图中关闭分支的释放由取消或超时直接触发，无需等待支付回调。没有发起支付的取消只需释放。Order 以订单行锁串行处理操作、定时扫描和事件，取锁后重新读取数据库 UTC 时间。截止点相等视为过期。**以 Order 裁决时间为准**，渠道时间只作为到账证据。代价是截止前已模拟到账但消息迟到也可能需要对账，避免释放后重新卖出同一件库存。

| 触发及前置状态 | 同一订单事务的写入 | 返回或后续 |
| --- | --- | --- |
| 待支付、未到期、已预占、支付 NONE，确认付款 | 分配 PM 号，paymentState 变 PROCESSING，写 StartPayment，保留原截止时间 | 202，禁止重复付款，仍可主动取消 |
| 同单曾发起同动作 | 核验归属后按已存 PM 号或 USER_CANCELLED 原因识别重放，不生成新命令 | 200 返回当前详情，包含已关闭或已支付的原结果 |
| 待支付且未到期，取消先赢 | CLOSING、USER_CANCELLED，清截止时间，写 ReleaseInventory，已有支付号则同事务写 ClosePayment | 202，释放回执后 CLOSED，关闭支付无需阻塞库存释放 |
| 截止已到且仍待支付 | 同上，原因为 PAYMENT_TIMEOUT。扫描、新动作及到账处理共用这一路径 | 新动作在关单事务提交后返回 409 ORDER_EXPIRED，不因抛错回滚关闭 |
| 匹配的成功回执，待支付且未到期 | PAID、SUCCEEDED、paidAt，清截止时间，同时写 ConfirmInventory | 保持 RESERVED，直到匹配的确认回执变 CONFIRMED。禁止取消 |
| 关闭中或已关闭收到有效到账 | paymentState=REVIEW，记录 paidAt 与差异，保留订单状态和关闭原因 | 告警，展示待核对。无库存确认、重新预占或退款成功声明 |
| 已关闭支付回执 | 仅关闭路径 PROCESSING → CLOSED | 未发起保持 NONE，已到账禁止被覆盖。冲突隔离 |
| 已支付遇确认延迟或终态冲突 | 保持 PAID，超时或冲突置 stockReview；合法确认补齐后清除延迟标志 | 核对原命令，绝不因等待过久释放库存。已证实冲突需人工核对 |

处理顺序为身份与入参校验、归属及重放判断、到期裁决、动作前置条件。状态更新检查旧状态、版本和影响行数，零行重读，不能凭请求顺序猜测结果。原创建超时、缺货拒绝及提前释放路径保持原状。取消后不自动回填购物车。

## 接口、事件与故障处理

- 新增 POST /api/mall/orders/{orderNo}/cancel 和 /simulate-payment（同一订单前缀），无请求体。仅 customer 本人，金额、币种、归属及回调结果均不接受浏览器赋值。原 GET 详情补 paymentState、paidAt、stockReview。列表、提交结果和双端详情认识 PAID，库存状态增加 CONFIRMED，关闭原因增加 USER_CANCELLED。
- 新增 GET /api/admin/payments/by-order/{orderNo} 到 Payment。User 通过独立空白名单 FLUXCORE_PAYMENT_READERS 发放 payment:read，建议同时要求 order:read。已有管理员不自动获得新权限。Order 原订单查询只增摘要，流水号仅 Payment 返回。支付页并行读取两个服务，分别显示读取时间，无跨库联查。
- [API 边界](../../../../doc/api/README.md)适用。Gateway 与服务各自验签、验证受众、scope、会话与归属或实时权限。严校方法和路径，未知路径 404、错误方法 405。沿用双端限流，429 后等待。禁自动重试 POST，返回 no-store、Date、X-Trace-Id 及统一外壳。401 重新登录只回详情，403 清权限，404 隐藏他人资源，409 重查，503 或断网先核实。日志排除令牌、收件信息与回调正文。
- 所有跨域写入按[消息契约](messaging.md)异步传递。支付投递和库存投递必须按事件类型精确选题，不能让现有库存发布器误领支付命令。

## 数据库影响

按[数据库设计](database-design.md)新增 Payment 独占的 fluxcore_payment，扩展订单状态约束和回执记录。沿用 MySQL 8.4 与现有 RocketMQ，无新增基础设施或跨域事务。

## 验收场景

| 规格 | 验收路径及需保留的证据 |
| --- | --- |
| [订单 AC-012～016](specs/order-checkout/spec.md) | 双页取消、账号 B 与员工越权、虚拟时钟控制截止点、回包丢失、失败回滚。记录请求次数、订单版本及命令唯一性 |
| [支付 AC-017～021](specs/simulated-payment/spec.md) | 100 次并发、零金额、异常回调、Broker 中断、迟到到账、员工撤权。记录支付号、入账数、TraceId、消费积压及恢复前后差异 |
| [库存 AC-022～023](specs/inventory-management/spec.md) | 同一订单号查预占头、实物、流水和结果事件。增加两款整单失败回滚、确认与释放互斥验证 |

## 发布、验证与回滚

沿用[上轮联调](../2026-12-20-add-order-checkout/review.md)的 JDK 25.0.2、Maven 3.9.9、MySQL 8.4.13、RocketMQ 5.3.2、Node 24.22.3 和 pnpm 11.25.0，便于对照已有实验。新支付链路尚未运行验证。

1. 在独立 MySQL、RocketMQ ACL 和合成账号环境验证。拟运行 Maven verify、九服务健康检查、两端 lint / format:check / typecheck / test:unit / build。按[页面方案](frontend-design.md)从真实入口回归，禁止用日常订单注入故障。
2. 先做扩展迁移与 ACL，再升级全部订单及库存消费者、读接口、Payment、User 和双端状态渲染。确认旧实例退出，检查消息分流与积压，最后在现有 order-local 上叠加 payment-local，启用新写路由和 VITE_PAYMENT_LOCAL。模拟器仅限显式本机环境和回环监听，不发布到生产。
3. 重复扣减、双终态命令、越权、金额不符仍入账均阻止发布。回退先禁新写和前端动作，保持新版读、消息消费者、超时释放与对账，待在途收敛。已写 PAID 后不可直接退到旧枚举，保留库表和流水。

## 待确认事项

建议一次确认以下四项及所链接的同版材料。确认前不建实施任务、不迁移、不调整授权。

1. 仅待支付可主动取消，含模拟支付处理中。采用固定用户取消原因，已支付不允许取消。
2. 本地一单一笔 CNY 模拟支付，允许零元显式确认。正常模拟成功，故障只由隔离测试注入。
3. Order 在截止点裁决。关闭后到账只记录待核对，首版不执行退款。
4. 独立支付库、两个支付主题和独立查询权限，Admin 放入现有交易中心。初始授权名单为空。
