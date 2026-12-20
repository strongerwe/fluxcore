# 订单和库存消息 · v1

沿用 EventEnvelope，必填 eventId（UUID）、eventType、aggregateId（订单号）、aggregateVersion、occurredAt（UTC）、traceId、schemaVersion=1、payload。命令与库存回执各自递增版本，不比较两服务版本。消息键用订单号，正确性不依赖 Broker 顺序。载荷不含消费者身份、地址、价格或令牌。

| 专用 Topic / 消费组 | eventType | payload 与规则 |
| --- | --- | --- |
| fc_order_stock_cmd_v1 / fc_inventory_order_v1 | ReserveInventory | commandId 等于 eventId，orderId 等于 aggregateId，lines 按 skuId 升序，每行正整数 long skuId、int quantity，互异，1–20 行 |
| 同上 | ReleaseInventory | 独立 commandId，同一 orderId，lines 空数组，库存按原预占释放 |
| fc_inventory_order_result_v1 / fc_order_stock_v1 | InventoryReserved、InventoryRejected、InventoryReleased | Ledger 现有 commandId、orderId、state、reason、lines，state 依次 RESERVED、REJECTED、RELEASED。提前释放 EARLY_RELEASE 明细为空；缺货 INSUFFICIENT；正常 OK |

- 环境隔离 Topic 和最小读写 ACL，订单只发命令，库存只发结果。校验来源、信封版本、事件类型、订单、命令关联和明细。相同 ID 不同内容或状态冲突持久隔离告警。拒绝外部 HTTP 指令。Starter 仅封装投递、重试与追踪，不依赖业务实体。
- 库存适配器在同一事务内调用 ReservationService.execute，映射 RESERVE / RELEASE，复用 command_receipt 去重。仅对本次真实命令新产生的 ORDER 结果登记 inventory_delivery，与原 Outbox 和库存同事务。发布器仅按登记 ID 关联读取，绝不补登记历史 PENDING、库存调整或演练数据。若原状态已 REJECTED，释放可无新事件，依靠原拒绝证据关闭。提前 RELEASE 先建终态，迟到预占无权重开。
- 两侧发布器短事务按到期索引领一批 50 条，跳过已锁行，租约 30 秒。事务外发送，Broker 成功确认后按租约持有人更新 SENT，库存侧同时更新原 Outbox。失败或租约过期沿用原 ID，按 1、5、30、120、300 秒退避，最多 6 次尝试后 DEAD。发送后崩溃允许重复。消费提交后才 ACK，瞬态失败最多重投 5 次后进死信。只保证至少一次投递与业务幂等。
- Order 将结果写入 inbox，与前置状态更新、库存版本和后续命令同事务。已处理同内容重复直接 ACK。库存版本大于已处理版本加一则持久 WAIT_GAP，收到缺失版本后按序推进；低版本仅核对历史。未知订单、异参或缺口超过 60 秒报警并保留证据。释放先到可为库存版本 1，不强求预占成功事件。超时扫描和回执竞争订单行锁，按状态及版本条件更新并核对影响行数。
- 每分钟核对超龄创建、关闭中、缺口、死信、最老待投递时长与释放滞留。按订单号、命令号、TraceId 分服务只读核对订单、库存头、预占行、流水及投递回执。修复原因后由授权人员按原 ID、原载荷重投并审计，先补缺口再恢复后续事件。禁止猜测释放完成、手工加库存或直接改终态。实际 Topic、客户端兼容和故障数据待验证。
