# FluxCore 九周计划

以一笔可追踪的订单贯穿两个前端。消费者在 Mall 搜索、下单、模拟支付、查询本人订单，运营人员在 Admin 查看同一笔交易的库存、支付及消息记录。先验收正确性，再扩大流量并注入故障。

**预算**　原七周约 120 小时，扩展后按 170 小时估算（含 Day 1，合理区间 160–180 小时）。以下为单人学习项目的时间预算，按周复估。Day 1 后端骨架及双前端初始化与 IDEA 后端调试已验收。管理端认证与人员权限已在本机验收，商城独立身份已完成本机联调。

## 里程碑与验收

| 周 | 小时 | 用户端 Mall | 管理端 Admin | 服务与验收证据 |
| --- | ---: | --- | --- | --- |
| 1 | 20 | 响应式首页、登录回调 | 管理布局、登录、人员管理与两种预置角色 | 先验证管理员授权、撤权和停用，再完成商城登录。两个 OAuth 客户端走授权码 + PKCE。通过网关验证允许访问、401、403 和下游 TraceId |
| 2 | 22 | 注册、地址、商品列表与详情、加购和修改数量 | 维护 SKU、价格和初始库存，查看消费者资料 | 用户、商品、库存和独立购物车。后台上架后前台可见，两个账号的购物车互不可见，重复操作不误增数量 |
| 3 | 26 | 结算、模拟支付、订单列表与详情、取消 | 按订单号查看交易快照、预占和支付状态 | 订单协调 Saga，Outbox 与 RocketMQ 投递。重复提交只生成一单，重复回调只记一次，超时释放库存，晚到支付可对账 |
| 4 | 20 | 抢购、领券、查询排队结果 | 创建活动、观察名额及积压 | Redis 原子资格控制与异步削峰。记录并发量、成功数、剩余量，验证无超卖、无重复领券 |
| 5 | 18 | 商品全文检索、筛选排序、本人订单搜索 | 按权限检索订单和查看索引进度 | 从基础查询切换到 ES 投影，测试乱序、重建、越权查询和限流降级。索引延迟不影响交易状态判断 |
| 6 | 16 | 展示失败原因和安全重试入口 | 订单事件时间线、异常消息和补偿记录 | 用 TraceId 关联跨服务日志，注入消费中断并验证恢复。对照 JVM、SQL 调优前后的吞吐与延迟 |
| 7 | 14 | 回归核心购买流程 | 只读故障诊断、证据链接 | Spring AI 与 MCP 关联指标、日志及追踪。用已知故障验证结论，拒绝越权与写操作 |
| 8 | 20 | 端到端与移动端回归 | 业务核对与权限回归 | 固定数据量和并发模型，记录吞吐、P95/P99、错误率、积压恢复时间以及订单、库存、支付对账差异 |
| 9 | 14 | 完整购买演示 | 异常定位演示 | 从干净环境复现成功与故障路径，交付架构决策、源码复盘、压测报告和演示脚本 |

**优先级**　第 3 周是首次端到端验收点。用账号 A 购买、账号 B 尝试读取、管理员核对记录，保存订单号和 TraceId。支付成功与库存确认要分别可查。重复交易和越权用例未通过时先修复，再开展秒杀。

工时不足时先缩减推荐位、报表美化、完整售后和 AI 展示。首版仅模拟支付，管理端以查询为主。真实支付、人工重放与退款操作、独立 App、小程序和 SSR 不纳入本轮。基础查询先按商品名称和订单号实现，第 5 周再验证全文搜索。

## 2026-12-18 · Day 1 追加计划

**今日目标**　用两个真实会话完成“管理员创建只读员工 → 授予管理员 → 撤回写权限 → 停用 → 重新启用”。以原令牌的实际 HTTP 响应和数据库结果验收。主线从认证中心开始，人员管理紧随其后。范围只含本地开发环境。

### 已提前完成

- [x] 验证 Node、pnpm 与 Vue 工具链，完成[双前端工程及浏览器验收](openspec/changes/archive/2026-12-18-initialize-web-apps/review.md)。
- [x] IDEA 下完成 Gateway、Auth 两端[断点与健康验证](Daily-Work-Report.md#idea-后端调试验证)。
- [x] 确定管理员、只读人员两种角色，起草 [secure-web-access 提案](openspec/changes/archive/2026-12-18-secure-web-access/proposal.md)、[认证设计](openspec/changes/archive/2026-12-18-secure-web-access/design.md)、[数据模型](openspec/changes/archive/2026-12-18-secure-web-access/database-design.md)和[验收场景](openspec/changes/archive/2026-12-18-secure-web-access/specs/admin-access/spec.md)。

### 今日执行记录

以下为工作量估算，包含在首周 20 小时预算中。前四项约 4 小时，完整演示及收尾另约 4 小时。Auth 与 User 分离后，若内部认证和中断恢复联调超时，另预留 1 小时，从首周后续展示任务调配。每阶段以验收结果更新，不能用页面预览代替真实授权。

| 完成 | 顺序与预算 | 交付 | 可观察结果 |
| --- | --- | --- | --- |
| ☑ | 1 · 20 分钟 | 评审设计、数据边界与回退方式 | 确认后保存基线并拆分实施任务 |
| ☑ | 2 · 55 分钟 | User 独立库、账号模型、初始管理员 | 重启不重置账号，数据库无明文密码 |
| ☑ | 3 · 100 分钟 | Auth 登录发令牌、User 校验凭据、Admin 回调与退出 | 授权码 + PKCE 登录，错误回调被拒，退出后原令牌失效 |
| ☑ | 4 · 65 分钟 | Gateway 转发到 User、令牌内省、当前身份 | 经网关获取本人信息，验证 200、401、403 与跨服务 TraceId |
| ☑ | 5 · 75 分钟 | User 人员管理 API、预置权限与审计 | 新建、查询、改角色、启停、重复账号和防自锁测试通过 |
| ☑ | 6 · 75 分钟 | Admin 人员列表和管理操作 | 可搜索、分页、创建员工、切换角色与启停；只读人员无写入口 |
| ☑ | 7 · 60 分钟 | 双会话、内部接口、并发和重启回归 | 旧令牌撤权后写入 403，停用后 401，重新启用仍须登录；保存脱敏证据 |
| ☑ | 8 · 30 分钟 | 验收、日报与学习沉淀 | 记录通过项和遗留问题，完成[技术复盘与 10 道面试题](doc/study/2026-12-18.md) |

[M7 复审记录](openspec/changes/archive/2026-12-18-secure-web-access/review-v2.md)中的单次 503 尚不能确定根因。已完成[并发内省优化](openspec/changes/archive/2026-12-18-optimize-introspection-client/review.md)与[本机 Nacos 故障恢复演练](openspec/changes/archive/2026-12-18-discover-admin-services/review.md)。

## 2026-12-19 · Day 2 与本周后续

1. 基于[商城身份验收](openspec/changes/archive/2026-12-18-add-mall-identity/review.md)，梳理商品中心的 SPU、SKU 和前后台查询边界。
2. 复测服务发现模式下的持续负载，梳理订单、库存、支付状态与事件，保持第 3 周交易闭环目标。
3. 自定义角色、组织架构、动态菜单和批量导入保留为后续候选。若首周超出预算，优先压缩展示类工作，保留权限回归。

## 2026-12-21 · Day 4 进度与下一步

周次代表计划里程碑。当前已交付第 4 周的主要业务功能，容量、终端兼容性和部分异常恢复实验仍需补证。

| 范围 | 已验证 | 后续核对 |
| --- | --- | --- |
| 第 1～2 周 | 双端登录、人员权限、商品、库存、地址和购物车 | 管理端消费者资料范围、真机输入和切换账号后的迟到响应 |
| 第 3 周 | 下单、取消、模拟支付、晚到账核对、库存确认与释放。单 Broker 支付死信已演练 | 订单预览 503 已于 Day 5 修复，待补长时间运行观察 |
| 第 4 周 | 营销中心、单件秒杀、满减券、锁定与核销。两类活动各 100 份均发完 | 降低高并发待确认比例，补充营销死信耗尽、长时负载及四域对账 |

## 2026-12-22 · Day 5 打包隔离与下一步

P0 [BUG-007 已验收归档](openspec/changes/archive/2026-12-22-fix-order-preview-timeout/review.md)。九个应用的普通包与可执行包已分离，运行中重打包后的直购、购物车、取消和模拟支付回归通过。长时间运行仍需单独观察。

1. P1 第 5 周先联合评审 Mall 商品和本人订单搜索、Admin 订单检索及索引进度。确定索引字段、归属过滤、乱序保护、重建切换与降级，交易仍读权威源。设计确认后再实施。
2. P2 按[日报](Daily-Work-Report.md)补足营销峰值与恢复实验，分别统计受理、待确认、最终发放和核销，避免混用不同计时区间。

## 变更顺序

1. [initialize-web-apps](openspec/changes/archive/2026-12-18-initialize-web-apps/proposal.md) 只覆盖两端独立工程和公共开发约定。
2. `secure-web-access` 先完成管理端认证、路由和员工权限。商城登录已独立验收，随后拆分用户地址、商品库存与 `introduce-cart`，为购物车补充第九个 Java 应用和启动检查。
3. `complete-order-flow` 串联结算、库存和模拟支付。可靠投递与消费幂等先独立验证，再接入交易。营销活动及交易联动已验收。后续按里程碑拆分搜索、治理及诊断。
4. 每项变更保留场景、验证命令、失败记录和回滚办法。按实际结果更新进度，历史验收数据保持原样。

## Day 1（2–3 小时）
- [x] 建立 GitHub 仓库 `strongerwe/fluxcore`。
- [x] 在根目录初始化 OpenSpec 并配置 Codex。
- [x] 创建 `initialize-project`，明确需求、设计、任务和验收标准。
- [x] 校验版本矩阵，记录官方依据和最小构建结果。
- [x] 完成提案与版本评审，确认后开始编码。
- [x] 创建 Maven 父工程与服务骨架、健康接口。
- [x] Compose 配置 MySQL、Redis、Nacos、RocketMQ、ES；分批启动。
- [x] 基础响应、异常、日志、消息信封；不做完整 Starter。
- [x] 构建、健康检查、记录失败项；验收后归档 OpenSpec 变更并按授权提交。

## 学习实验
每个实验记录假设、环境、故障注入、指标、方案、源码入口、结果、局限。重点：RocketMQ CommitLog/ConsumeQueue/回查/重试；Redis Lua、锁续期与失效；Sentinel 限流与熔断；ES Lucene/倒排/Refresh/Merge；HTTP 代理、连接池及虚拟线程；Spring Security 过滤器链。
Seata AT/TCC、RocketMQ 事务消息、WebClient 对比、灰度、Kubernetes、向量检索按余量安排；不得为覆盖技术而牺牲主链路。

## 2026-12-23 · Day 6 搜索投影

P1 [搜索功能](openspec/specs/search-projections/spec.md)已验收并归档。商城商品与本人订单搜索、后台订单检索和索引进度已交付。[维护窗口验证](openspec/changes/archive/2026-12-23-add-search-projections/review-v4.md)通过，原权限、读别名和服务已恢复。BUG-008、BUG-009、BUG-010 均已关闭。

### Day 6 · 秒杀反馈与可靠性验证

[秒杀领取优化](openspec/changes/archive/2026-12-23-optimize-flash-claim-feedback/review.md)已验收归档，完成第 4 周降低待确认比例的目标。本机 1,000 并发三轮对照，待确认从 2,487/3,000 降至 0/3,000，低并发下 P95 略有增加。已验证短时 Broker 中断后继续发放，本机已启用合并复核，默认配置仍关闭。

下一阶段按以下顺序补证。

1. 在隔离环境演练营销消息重试耗尽和死信恢复，检查恢复前后每人每场只有一份权益。
2. 用订单号与权益标识核对订单、库存、支付和营销四域。覆盖主动取消、超时关闭、支付成功与重复事件。
3. 经 Gateway 和 OAuth 持续施压，分开记录首响和最终结果，跟踪连接池等待、慢 SQL 与订单预览耗时，再评估限流和熔断需求。

## 2026-12-24 · Day 7 秒杀故障恢复

[阶段复盘](doc/FluxCore-秒杀第一阶段专项技术复盘.md)已补齐经网关的阶梯压测、消费死信重投和 8 笔交易对账。[BUG-011 验证](openspec/changes/archive/2026-12-25-fix-flash-quota-recovery/review.md)覆盖提交前回滚、提交中断连和成功回包丢失。默认关闭提前恢复，健康单名额样本均在 10 秒内重新开放。尚未人工验收。

1. P0 验收 BUG-011，明确通过后再同步规格与归档。
2. P0 评审 [BUG-012](doc/FluxCore-Bug防复发清单.md) 的同机消费者标识冲突。检查共享消息组件的各通道，验证双实例启动、退出、重启后的队列分配、积压、在途量和权益唯一性。
3. P1 补齐真实带券超时释放、生产者发送失败恢复及持续负载下用户等待时间与查询成本的对照。

## 2026-12-25 · Day 8 交易与消息可靠性

P0 已验收归档 [BUG-011](openspec/changes/archive/2026-12-25-fix-flash-quota-recovery/review.md) 和 [BUG-012](openspec/changes/archive/2026-12-25-fix-rocketmq-client-identity/review.md)。本机 Marketing 已在验收前切换。随后通过 IDEA 逐个切换 Search、Product、Inventory、Payment 和 Order，六个服务共 18 个消息客户端标识，未发现重复。10 个后端健康检查和 2 个前端首页均通过，9 个消费组均在线，核验时积压和在途消息均为 0。

P1 [隔离验证与逐轮对照](doc/experiments/2026-12-25/README.md)已完成。带券超时、取消和支付的四域结果一致。生产者重试耗尽后须先核对消费结果，不能仅凭 DEAD 判断未发放。

P2 [持续负载和故障对照](doc/experiments/2026-12-25/p2.md)已完成。候选节奏减少约一半反馈 GET，但未消除连接池排队。[商城轮询](openspec/changes/archive/2026-12-25-optimize-flash-result-polling/design.md)和[发放对账](openspec/changes/archive/2026-12-25-reconcile-marketing-grants/design.md)已于 2026-12-25 通过用户验收。两个开关默认关闭，本机已启用。已同步 [商城首查](openspec/specs/marketing-claims/spec.md) 与 [营销发放对账](openspec/specs/marketing-grant-reconciliation/spec.md) 共 3 条需求、7 个场景，两项变更均已归档。详见[商城评审](openspec/changes/archive/2026-12-25-optimize-flash-result-polling/review.md)和[对账评审](openspec/changes/archive/2026-12-25-reconcile-marketing-grants/review.md)。

## 2026-12-26 · Day 9 对账与交易性能

P0 [历史扫描、未决年龄与缺失 Outbox 核查](doc/experiments/2026-12-26/README.md)完成。101 条实测整轮约 60 秒，10,000 条按默认调度估算约 99 分 31 秒。最老未决年龄仅代表当前页。

P0.1 [领取优先与全局快照](doc/experiments/2026-12-26/queue-first.md)已实现并完成隔离实验。10,000 条历史下首批 24 ms，识别 4 条超龄领取。复测预览 P95 中位数由 100.14 升至 179.03 ms，超过 10% 门槛，暂缓启用。日常库和开关未改，保留在途变更。

P1 [订单预览尾延迟定位](doc/experiments/2026-12-26/preview-latency.md)完成首轮隔离验证。确认 Auth 到期复核锁等待和并发认证竞争，商品与库存偶发慢请求仍需细分。增强对账继续暂停启用。

P2 设计异常消息人工处置权限、幂等与审计。

晚间 P1.1、P1.2 [认证链路联合设计 v1](openspec/changes/archive/2026-12-28-reduce-checkout-auth-contention/design.md)已于 Day 10 确认，提前复核与预览本人地址合并读取已实现，见[隔离验证记录](openspec/changes/archive/2026-12-28-reduce-checkout-auth-contention/review.md)。两个开关默认关闭。保持 [Day 9 日报](Daily-Work-Report.md#2026-12-26--day-9-营销对账与订单预览尾延迟) 中的性能验收待办。

## 2026-12-27 · Day 10 订单预览认证优化

P0 [四组隔离对照](doc/experiments/2026-12-27/checkout-auth.md)完成。双开时同步抢购预览 P95 中位数下降 32.1%。本机 Auth、Order 已通过 IDEA 启用本次实验参数，代码默认关闭。等待商城完整下单人工验收，暂不归档。

P1 [营销增强对账](openspec/changes/archive/2026-12-28-prioritize-queued-grant-reconciliation/review.md)仍需固定认证双开后独立复测 A/B/C 三组。今日未切换营销开关。详见 [Day 10 日报](Daily-Work-Report.md#2026-12-27--day-10-订单预览认证优化与四组对照)。

## 2026-12-28 · Day 11 订单预览认证验收

P0 本机验收通过，[评审与验收记录](openspec/changes/archive/2026-12-28-reduce-checkout-auth-contention/review.md)已归档。同步[机器凭据提前复核](openspec/specs/admin-access/spec.md)与[预览地址授权](openspec/specs/order-checkout/spec.md)，共 2 条需求、8 个场景。

P1 [营销增强对账九轮复测](doc/experiments/2026-12-28/queue-first.md)通过。领取优先组发放 P95 中位数较原调度增加 0.62%，预览下降 23.28%。[实施复评](openspec/changes/archive/2026-12-28-prioritize-queued-grant-reconciliation/review-v2.md)验收通过，规格已同步归档，日常库与营销开关保持不变。

P2 [营销异常消息处置 v1](openspec/changes/archive/2026-12-28-design-marketing-message-intervention/review.md)已通过隔离验收并归档，3 份正式规格已同步。[BUG-014 受理后旧详情显示](openspec/changes/archive/2026-12-28-refresh-grant-message-after-decision/review.md)已在 6174 通过人工验收，BUG-014 已关闭并归档，[前端正式规格](openspec/specs/web-applications/spec.md)新增 1 条需求、5 个场景。仅 DEAD 且排队证据完整的原事件可启动一次恢复周期。另跟踪 [BUG-013](doc/experiments/2026-12-28/grant-restart.md)，已定位旧连接占用队列，[隔离恢复 v1](openspec/changes/archive/2026-12-28-bound-grant-consumer-recovery/review.md)四组验证已验收，BUG-013 已关闭，[正式规格](openspec/specs/rocketmq-client-identity/spec.md)已同步归档。

[日常消费恢复与运维中心](openspec/changes/archive/2026-12-28-enable-local-marketing-operations/review.md)已通过本机验收并归档，三份规格新增 3 条需求、8 个场景。5174 已向指定管理员开放异常消息查询和恢复权限。五分钟观测无新增流量，新消息消费耗时待自然流量验证。未提交日常恢复请求。
