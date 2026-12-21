# MySQL 数据库设计 · 订单取消与模拟支付 v1

## 需求与数据归属

AC-012～023。根据[订单 V1 建表脚本](../../../../fluxcore-order/src/main/resources/db/migration/V1__order_checkout.sql)与既有隔离测试 MySQL 8.4.13 设计。拟用 InnoDB、utf8mb4_0900_ai_ci，标识符和枚举用 ascii_bin，时间 DATETIME(6) UTC，Java 用 Instant，金额为分 BIGINT 映射 long，非负。以下均为设计，未创建库、账号或 SQL 脚本。禁止跨库外键、共享表、跨服务直接读取及分布式锁。

## 表、字段与约束

约定 N=非空，?=可空，无默认值时由写入方显式提供。订单号 CHAR(34) 前缀 FC，支付号 PM、模拟交易号 TX 同长度，后缀 32 位大写十六进制。事件、命令与回调 ID 为 CHAR(36) UUID。标识映射 String，状态映射枚举，布尔为 BOOLEAN。每域持有自己的表与运行账号。

### Order · fluxcore_order

| 表与字段 | 变更与约束 | 用途 |
| --- | --- | --- |
| trade_order.status / stock_state / close_reason | 原 VARCHAR(24/16/32)，扩展 status CHECK 允许 PAID。库存增加 CONFIRMED，原因增加 USER_CANCELLED | 原状态和超时索引保留。支付处理中仍为 PENDING_PAYMENT |
| trade_order.payment_no / payment_state | CHAR(34) ? UNIQUE，VARCHAR(16) N 默认 NONE，CHECK 限 NONE、PROCESSING、SUCCEEDED、CLOSED、REVIEW | 同一订单行只分配一次支付号。NONE 时无支付号，其余必有 |
| trade_order.paid_at / stock_review | DATETIME(6) ?，BOOLEAN N 默认 false | SUCCEEDED、REVIEW 保留到账时间。库存确认滞留或冲突置位 |
| order_payment_inbox | event_id 主键，order_no、payment_no、event_type VARCHAR(32)、envelope JSON、received_at、status VARCHAR(16) 全 N，UNIQUE(payment_no,event_type) | 按原事件比对重复，状态 APPLIED 或 WAIT_TIME。与库存的 UNIQUE(order_no,stock_version) 分离 |
| order_outbox | 复用 UNIQUE(order_no,event_type) 与投递租约 | 每单至多一个 StartPayment、ClosePayment、ConfirmInventory、ReleaseInventory。跨类型互斥依靠行锁和条件更新，不能靠这个唯一键保证 |

订单先按 order_no 锁一行，校验本人，所有状态变更递增 version，只有库存回执推进 stock_version。发起支付同一更新限定 payment_state=NONE、status=PENDING_PAYMENT、stock_state=RESERVED 和截止时间。支付成功与确认命令，关闭与释放及可选关闭支付命令，分别各为一个事务。状态写入影响行数须为 1。金额读取原 amount_cent，币种固定 CNY，无客户端金额列。

### Payment · 新库 fluxcore_payment

| 表 | 字段、类型与可空性 | 约束与写入 |
| --- | --- | --- |
| payment_order | payment_no 主键，order_no、start_command_id 各唯一，amount_cent、currency CHAR(3) 固定 CNY、expires_at、state VARCHAR(12)、version BIGINT 默认 1、created_at、updated_at 全 N。close_command_id ? UNIQUE，paid_at ? | 一单一笔。PENDING → SUCCEEDED 或 CLOSED。关闭先到直接建 CLOSED。成功才有 paid_at。closeRequested 由 close_command_id 非空派生，channel 固定 SIMULATED |
| simulated_callback | callback_id 主键，payment_no、transaction_no 各唯一，payload JSON、status VARCHAR(12)、due_at、attempts INT 默认 0 全 N，last_error VARCHAR(64) ? | 首次受理与回调任务同事务。PENDING、DONE、CANCELLED、DEAD。载荷保留不可变的模拟交易号、金额、币种及关联标识 |
| payment_ledger | transaction_no 主键，payment_no、callback_id 各唯一，order_no UNIQUE、amount_cent、currency CHAR(3)、paid_at、trace_id VARCHAR(64) 全 N | 模拟成功流水只追加，不改写。未成功时 API transactionNo 为 null |
| payment_inbox | event_id 主键，order_no、event_type VARCHAR(32)、envelope JSON、received_at 全 N，UNIQUE(order_no,event_type) | 命令与支付状态同事务，重复比较载荷。关闭先到也保存原启动标识 |
| payment_outbox | event_id 主键，order_no UNIQUE，event_type VARCHAR(32)、envelope JSON、created_at、status VARCHAR(12) 默认 PENDING、attempts INT 默认 0、due_at 全 N。lease_id ?、last_error VARCHAR(64) ? | 每单仅一个终态事件。成功流水、任务完成、支付状态和事件同事务，关闭请求不能覆盖成功事件 |

首次建单并发由 order_no 唯一约束裁决，冲突回滚后重读，逐字段比对。后续统一先锁支付单再锁回调任务，扫描只取候选 ID，不持任务锁反向等待支付单。冻结回调身份与金额，重复不再入账。任务失败回滚后独立按前置状态记重试。按原订单号和 payment_no 查关联，禁止一单多渠道。

### Inventory 和冲突证据

沿用 fluxcore_inventory 原 reservation、reservation_line、command_receipt、inventory_outbox、inventory_delivery 及库存流水。新增确认动作复用原命令事务。Order、Payment、Inventory 各自新增本域 trade_message_conflict（id BIGINT 自增主键，source_id VARCHAR(64)、payload_digest CHAR(64)、reason VARCHAR(64)、trace_id VARCHAR(64)、created_at 全 N，order_no ?，UNIQUE(source_id,payload_digest,reason)）。冲突业务事务回滚后单独持久化再 ACK。记录摘要和关联键，原文由受控消息留存，不记令牌或地址。User 本版只加本地授权配置，无人员表变更。

## 查询与索引

| AC 与拟测数据量 | 查询与索引 | 写入代价与 EXPLAIN 目标 |
| --- | --- | --- |
| 012～017，10 万订单 | 订单号唯一定位；原 ix_timeout(status,deadline_at,id) 扫超时；新增 (status,stock_state,paid_at) 查滞留确认 | 状态写入维护二级索引，预期 const 或 range |
| 018～021，10 万支付单 | payment_order.order_no、payment_ledger.payment_no 唯一定位，不扫流水。按 (state,expires_at) 查到期 | 一笔写多棵索引，预期 const/ref |
| 019～023，积压 1 万条 | 回调和支付 Outbox 各用 (status,due_at,主键)，支付回执 (status,received_at)，冲突表 (order_no,created_at) | 按批领取，预期 range。记录扫描数、锁等待、P95 及恢复时间 |

## 脚本、迁移与回退

拟在各模块 src/main/resources/db/migration 下分别新增 Order V2、Payment V1、Inventory V3，执行前复核最新编号、实际 CHECK 名称、时区、表规模、复制和元数据锁。扩展前先备份并在隔离库演练，旧订单初始化 NONE、无支付号和到账时间，不生成历史消息。原有未过期待支付订单可沿用剩余倒计时。建库与迁移身份分离，Payment 无其他域库权限，流水仅允许 SELECT、INSERT。

先停新增动作，继续处理已受理消息。回滚保留历史新状态及读取能力，不删库表，不强改已支付。MySQL DDL 需逐步核对，不能依赖应用事务回滚。无需 Redis 或 ES 重建。

## 验证证据

已做静态脚本与代码比对。待在独立库验证约束、原有订单升级、锁竞争、事务注入失败、执行计划、旧版本兼容、回执乱序和账实复核。上述数据量是实验计划，暂无性能实测。
