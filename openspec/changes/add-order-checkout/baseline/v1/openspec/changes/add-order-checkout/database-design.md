# MySQL 数据库设计 · 订单确认与下单 v1

## 需求与数据归属

AC-001 至 011。Order 独占新库 fluxcore_order，Inventory 仅在 fluxcore_inventory 增加投递登记。沿用本地 MySQL 8.4.13 基线，InnoDB、utf8mb4_0900_ai_ci，标识符使用 ascii_bin，DATETIME(6) 统一 UTC。部署前复核实例版本、时区、表名、授权和元数据锁。无跨库读写、外键或业务实体共享。

## 表、字段与约束

以下为逻辑字段。未注明字段 NOT NULL 且无默认值。BIGINT 对应 Java long，金额为分，INT 对应 int，时间对应 Instant，JSON 映射本域不可变记录。外部订单号 FC 加大写无连字符 UUID，内部自增 ID 不对外。

| 表与字段 | 变更 | 类型与长度 | 可空与默认值 | 业务含义及 Java 映射 |
| --- | --- | --- | --- | --- |
| order_preview | 新表 | preview_id CHAR(36) PK，customer_id BIGINT，source VARCHAR(8)，cart_version BIGINT，address_id、address_version BIGINT，snapshot JSON，created_at、expires_at DATETIME(6)，order_no CHAR(34) UNIQUE | 直购车版本 NULL，未消费单号 NULL | UUID 确认号。快照含标准化地址、商品行和费用，按主体查询，过期未消费可分批清理 |
| trade_order | 新表 | id BIGINT 自增 PK，order_no CHAR(34) UNIQUE，preview_id CHAR(36) UNIQUE，customer_id BIGINT，source VARCHAR(8)，cart_version BIGINT，shipping JSON，amount_cent BIGINT | 直购车版本 NULL | UNIQUE(customer_id,cart_version)，MySQL 允许多条 NULL。来源 CART 必有非负版本，DIRECT 必为空。订单保留确认号供回查 |
| trade_order 状态字段 | 同表 | status VARCHAR(24)，stock_state VARCHAR(16)，close_reason VARCHAR(32)，version、stock_version BIGINT，created_at、updated_at、deadline_at、reserved_at、closed_at DATETIME(6) | version 默认 1，stock_version 默认 0，原因、预占及关闭时间初始 NULL，非计时态 deadline_at NULL | 库存初始 UNKNOWN；状态枚举见主设计。状态变更按旧版本与前置状态更新，影响行数必须为 1 |
| order_line | 新表 | order_id、product_id、sku_id BIGINT，name VARCHAR(255)，specs JSON，unit_price_cent、quantity INT，line_cent BIGINT | 规格为空对象时存 {} | PK(order_id,sku_id)，同库外键指向 trade_order.id。数量 1–99，单价 0–999999999，行总额等于单价乘数量 |
| order_outbox | 新表 | event_id CHAR(36) PK，order_no CHAR(34)，event_type VARCHAR(32)，envelope JSON，created_at DATETIME(6)，投递字段见下 | 无 | UNIQUE(order_no,event_type)，一单至多一次预占命令、一次释放命令 |
| order_inbox | 新表 | event_id CHAR(36) PK，order_no CHAR(34)，stock_version BIGINT，envelope JSON，status VARCHAR(16)，received_at DATETIME(6) | 无 | UNIQUE(order_no,stock_version)，WAIT_GAP / APPLIED。冲突原文转死信保存，不覆盖 |
| inventory_delivery | 库存新表 | event_id CHAR(36) PK，投递字段见下 | 无 | 外键关联 inventory_outbox.event_id，只有本流程新结果可入表 |
| 两侧投递字段 | 上述两表共用定义 | status VARCHAR(12)，attempts INT，due_at DATETIME(6)，lease_id CHAR(36)，last_error VARCHAR(64) | PENDING、0，租约与错误可空 | due_at 初始为创建时间，领取后为租约到期时间。只存错误码 |

shipping 固化 recipient、phone、province、city、district、detail，不联表追历史。金额为行合计，运费和优惠本版恒零。提交事务写订单、明细、Outbox 并更新确认行，任一步失败全回滚。预览只存短期副本，到期 24 小时后每批清理 100 行，锁行复核到期；清理后凭本人和 trade_order.preview_id 找回已提交结果。订单不随预览级联删除。运行账号仅授各自业务表所需 DML，DELETE 仅限预览清理，存量订单不开放删除。

## 查询与索引

| AC 与数据量 | 过滤、排序与分页 | 索引列顺序及理由 | 写入代价 | EXPLAIN 预期与实测 |
| --- | --- | --- | --- | --- |
| 004、009、010，拟 10 万单 | 本人列表按 id DESC，每页 20，游标为上一页末订单号，先按本人定位 id | (customer_id,id)，详情与确认号走唯一索引后复核主体 | 创建多维护一棵树 | range / const，待测 |
| 001–005，最多 20 行 | 明细按订单读取；清理到期预览 | 行主键前缀；预览 (expires_at,preview_id) | 每次预览与行写入 | ref / range，待测 |
| 006–008，拟 20 万消息 | 到期扫描分状态，按截止时间每批 50 | 订单 (status,deadline_at,id)，两侧投递 (status,due_at,event_id)，收件 (status,received_at) | 每次状态迁移更新索引 | range，待测 |

## 脚本、迁移与回退

拟新增 fluxcore-order/src/main/resources/db/migration/V1__order_checkout.sql 和 fluxcore-inventory/src/main/resources/db/migration/V2__inventory_delivery.sql。独立迁移身份先核对 Inventory V1 及外键字段排序规则。无老数据回填，短锁等待失败即停止。先建表后开功能，按主设计排空在途单再退版本，保留数据。无缓存和 ES 重建。

## 验证证据

已静态核对 Inventory V1 表结构和原有按列位置写入方式，因此独立建表。上述 SQL 尚未创建或执行。待验证唯一键并发、预览清理与提交竞争、事务故障、乱序回执和索引计划。
