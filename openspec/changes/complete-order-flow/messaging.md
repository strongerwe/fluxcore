# 消息与模拟回调契约 · v1

沿用[现有信封和退避策略](../archive/2026-12-20-add-order-checkout/messaging.md)。eventId 为 UUID，aggregateId 与消息键为订单号，aggregateVersion 为发送域版本，另含 eventType、schemaVersion=1、occurredAt（UTC）、traceId、payload。每个主题仅允许下表生产者写、指定消费组读。新建支付专用身份，授权通过私有配置注入，不允许匿名或通配授权。

| 生产者 → 消费者 | Topic / 消费组 | eventType、载荷与效果 |
| --- | --- | --- |
| Order → Payment | fc_order_payment_cmd_v1 / fc_payment_order_v1 | StartPayment、ClosePayment。均含 commandId=eventId、orderNo、paymentNo、amountCent、currency=CNY、expiresAt。Start 使用原支付截止时间，Close 复用原启动快照，另带关闭原因 |
| Payment → Order | fc_payment_order_result_v1 / fc_order_payment_v1 | PaymentSucceeded 或 PaymentClosed。含 orderNo、paymentNo、amountCent、currency、startCommandId；成功另含 transactionNo、paidAt，关闭带 closeCommandId（本地到期可空） |
| Order → Inventory | fc_order_stock_cmd_v1 / fc_inventory_order_v1 | 新增 ConfirmInventory，commandId=eventId、orderId、lines 空数组，按原预占行确认。保留预占和释放格式 |
| Inventory → Order | fc_inventory_order_result_v1 / fc_order_stock_v1 | InventoryConfirmed。commandId 对应确认命令，orderId、state=CONFIRMED、reason=OK、lines 与预占明细一致。正常库存版本 2 |

## 受理与回调

1. Order 同一事务写订单和支付命令。Close 可能先于 Start，故 Close 也携带 startCommandId，取自原启动 Outbox，保存至流程收敛后。订单版本允许跳号，支付命令按业务前置条件处理，不等待无关版本。
2. Payment 按订单号串行创建或读取支付单，核验原启动标识、支付号、金额、币种、截止时间和来源。首次启动且未到期才写 PENDING 与一条持久模拟回调任务。关闭先到建立 CLOSED 记录并发关闭结果，迟到启动仅确认接收。已到期启动直接关闭。回调执行时也复核截止时间。
3. 模拟器仅本地进程消费本库任务，无 HTTP 回调、无客户端指定成功或外部扣款。消费任务时锁支付单，验证回调 ID、模拟交易号、来源、订单、支付号、金额和币种，PENDING → SUCCEEDED、模拟流水、任务完成与成功 Outbox 原子提交。关闭先锁定则取消未执行任务，成功先提交则保留 SUCCEEDED，标记收到关闭请求，不再发关闭结果。相同回调重放返回已有证据，异参隔离。首版只有确定成功或到期关闭，技术失败有限重试，不创建第二笔支付。
4. Order 以支付专用 Inbox 验证原命令、金额、时间和身份关联。PaymentClosed 先于扫描抵达且订单仍待支付时，在本域核实到期后走超时释放；时钟偏差时先挂起复核，禁止提前关单。关闭后到账与重复成功按[裁决表](design.md#方案与取舍)处理。两个相反的支付终态视为冲突，不用新消息覆盖历史。
5. ConfirmInventory 必须显式扩展消息解码、发送端事件选择与 Order 回执校验。库存只允许 RESERVED → CONFIRMED，锁定原 SKU 集合，扣实物和预占、写流水、回执、事件和投递登记同事务。已释放收到确认须显式持久告警，不能沿用旧的 RELEASED 冲突忽略分支。已确认收到释放同样告警。Order 只在 PAID 且原命令和明细匹配时应用确认。原库存 WAIT_GAP 与提前释放逻辑保持。

## 投递与核对

- 各域只投递已登记类型，原库存命令、结果和支付命令、结果各用独立路由。Outbox 50 条一批、30 秒租约、事务外发送、按租约回写。1、5、30、120、300 秒退避，共 6 次后 DEAD。模拟任务同样有限重试，重试计数在失败事务外保存。消费者本地事务成功才 ACK，瞬态失败最多重投 5 次。业务冲突持久隔离后 ACK，隔离失败不 ACK。
- 每分钟检查最老待发时间、DEAD、版本缺口、已支付未确认及关闭后仍处理中。超过 60 秒未确认标记 stockReview，合法回执到达后解除延迟提示。受信的支付成功已写但事件尚未消费时，后台以 Payment 与 Order 两份独立结果显示差异，不擅自更改任何状态。
- 用订单号、支付号、命令号、事件号和 TraceId 分域只读定位。先核对支付流水、订单裁决、库存头和投递记录，再由授权人员按原 ID 与载荷受控恢复并审计。禁止把未送达当失败重新创建支付，禁止修改终态或手加库存。单次交付可能重复，保证业务效果幂等。
