# 主动取消与模拟支付 · 2026-12-21 开发验证

[设计确认](design-confirmation.md) · [前端方案](frontend-design.md) · [启动及回退](../../../../doc/local-infrastructure.md#主动取消和本地模拟支付)

2026-12-21 用户确认商城取消、模拟支付和后台查询验收通过。订单、库存及模拟支付规格已同步并归档。仅本地模拟，无真实钱包、渠道和退款。

## 事务与故障证据

使用隔离 MySQL 8.4.13、RocketMQ 5.3.2、两个合成买家和独立员工授权。以下数据来自本轮临时环境，故障注入未作用于日常服务。仅保留统计，不提交凭据及数据库快照。

| 场景 | 观察结果 |
| --- | --- |
| AC-012～013 | 两次并发取消返回 202、200，终态关闭并释放。跨买家 404，错端 401，多余字段 400，已支付取消 409。 |
| AC-014～015 | 延迟成功事件后先取消，保留 CLOSED / REVIEW / RELEASED 和一笔流水，确认命令为 0。截止点在 OrderTransactionTest 用数据库时间验证。注入 Order Outbox 失败返回 503，支付状态仍 NONE。 |
| AC-017～018 | 同单 100 次请求，1 次 202、99 次 200，入账 1 笔。PaymentBookTest 覆盖零金额、提前关闭、重复及篡改金额。阻断 Payment Outbox 时仍为 PENDING、流水 0，恢复后流水 1。 |
| AC-019～021 | Broker 暂停 4 秒，启动命令留待投递，恢复后完成。原 ID 重投 StartPayment、PaymentSucceeded 和 ConfirmInventory 无重复扣减。员工撤权后原令牌访问网关和 18086 均 403，买家令牌 401。 |
| AC-022～023 | 支付成功后实物 200 → 198，预占归零。全轮 10 单中 5 笔支付确认、4 笔未支付关闭释放、1 笔晚到核对并释放。6 笔独立流水，实物 192、预占 0，订单和支付待发均为 0。 |

评审入口为 Order 的 TradeFlow、Payment 的 PaymentBook、Inventory 的 InventoryMessages、共享 ReliableChannel。核对订单加锁后判定截止和归属、状态与 Outbox 同事务、原预占确认与释放互斥、迟到到账仅保留证据。消费按至少一次投递设计，冲突查 trade_message_conflict。隔离事务生成每域十万行及一万回调后回滚，EXPLAIN 订单与支付单和流水单号点查 const，ix_confirmation 范围估计 100 行，ix_due 范围扫描配合 eq_ref，未做长时吞吐测量。

## 页面和构建

- Node 24.22.3、pnpm 11.25.0。两端 typecheck、lint、format:check、test:unit、build 通过，Mall 39、Admin 57。支付开关开启和关闭两种构建均通过，Admin 单测另验证关支付保留订单路由。
- AC-016、020 和 BUG-001～004。隔离 Chrome 运行 [回归脚本](../../../../scripts/check-order-checkout.cjs)，覆盖商品直购和购物车回跳、支付丢包后只查不重发、弹窗 Esc 与焦点、刷新库存结果、取消释放。后台检查工作台、交易中心、展开与收起侧栏、手机抽屉、粘贴含空白小写单号、支付与订单互查。宽度 375、768、1440。首次回归遇到购物车加载时序与箭头选择器偏差，修正等待和定位后通过。
- JDK 25 执行 mvn -o verify，首次沙箱限制 Mockito 附加，正常环境重跑成功。首轮跳过库存事务套件，另起临时 MySQL 同时启用三个域后，93 项中 68 通过、25 项因其他隔离条件未启用而跳过。InventoryTransactionTest 9 项、OrderTransactionTest 2 项、PaymentBookTest 1 项均通过。python3 scripts/check-services.py 验证九服务及端口冲突。
- 未覆盖真机软键盘、关闭开关后的全浏览器流程、长时间断网和完整死信耗尽。双款预占失败、唯一键冲突回滚、逆序与并发确认释放已由库存事务套件补验。

## 日常环境

订单与库存已备份并试恢复。首次迁移时 USE 紧邻注释，建好支付库后中止。核对对象、修正换行后只执行剩余升级及授权，保留原 Broker 卷。IDEA 服务连接各自日常库，9 个健康端点 UP，双端 200，四消费组积压 0。初始管理员保留 order:read，支付名单为空时双入口 403。之后按用户要求单独为本地管理员开通 payment:read，实际从交易中心进入支付记录，网关及直连对不存在的单号均返回 404 PAYMENT_NOT_FOUND。临时测试容器已停。回退先止写，保留消费和对账，不降级覆盖已支付状态。
