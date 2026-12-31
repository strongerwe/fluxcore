# MySQL 数据库设计 · 售后 v1

## 需求与数据归属

AC-2001–16。沿用 MySQL 8.4、InnoDB。Order 管申请与审核，Payment 管模拟退款，Inventory 管实物回补。禁止跨库查询或外键。业务时间 DATETIME(6) 存 UTC，Java Instant，业务号 ASCII 二进制比较，文本 utf8mb4。以现有迁移为静态依据，发布前核实实例版本、字符集、排序规则、时区、约束名、空间及长事务。

## 表、字段与约束

以下为拟议结构。ID 和金额 BIGINT 映射 Long，枚举和编号用 VARCHAR 或 CHAR 映射 String，JSON 映射本服务快照。除标注可空的字段外均非空显式写入。所有事实带 created_at，状态行带 updated_at。

| 表与字段 | 变更 | 类型与长度 | 可空与默认值 | 业务含义及 Java 映射 |
|---|---|---|---|---|
| Order.after_sale | 新增 | id BIGINT 自增主键，case_no / order_no / payment_no CHAR(34)，order_id、customer_id、amount_cent BIGINT，currency CHAR(3)，type、state、reason、review_stage VARCHAR(32)，version BIGINT | version 默认 0，refund_at、restocked_at、deadline_at 时间及 review_stage 可空 | case_no 唯一，order_id 引用 trade_order.id，正金额；商品快照沿用不可变 order_line |
| Order.after_sale.guard_order_id | 生成列 | BIGINT，唯一 | REJECTED、WITHDRAWN 为 NULL，其余取 order_id | 含完成及待核对，防止同单多次退款。withdrawn/rejected 可再次申请 |
| Order.after_sale_return | 新增 | case_id BIGINT 主键，carrier VARCHAR(16)，tracking_no VARCHAR(40)，sent_at 时间 | 无默认 | 本库外键，承运商与规范运单联合唯一，登记不可改 |
| Order.after_sale_action | 新增 | id BIGINT 自增主键，case_id、actor_id BIGINT，domain VARCHAR(12)，request_id CHAR(36)，action、before_state、after_state、reason_code VARCHAR(32)，digest BINARY(32)，trace_id VARCHAR(64) | 初始前态、原因可空 | 唯一 (domain,actor_id,request_id)，摘要含动作、目标、规范正文。系统回执用 SYSTEM、0、事件号。时间线只追加 |
| Payment.refund_ledger | 新增 | refund_no CHAR(34) 主键，case_no、payment_no、order_no CHAR(34)，command_id CHAR(36)，amount_cent BIGINT，currency CHAR(3)，trace_id VARCHAR(64) | 无默认 | 四个业务关联号分别唯一，核对支付流水。原 payment_ledger 不改 |
| Inventory.after_sale_restock | 新增 | case_no CHAR(34) 主键，order_no、refund_no CHAR(34)，command_id CHAR(36)，digest BINARY(32) | 无默认 | 三个关联号分别唯一，整单原子回补。逐 SKU 流水 source_id 为售后号 |
| Inventory.stock_movement | 扩展 CHECK | kind VARCHAR(24) 增加 RESTOCK | 保持原定义 | 不改历史种类，原 (sku_id,version) 唯一。新版本先兼容读取 |
| 三库各自的 after_sale_outbox、after_sale_inbox | 新增 | event_id CHAR(36) 主键，case_no CHAR(34)，event_type VARCHAR(40)，command_id CHAR(36)，digest BINARY(32)，status VARCHAR(16)，trace_id VARCHAR(64) | 发件另有 envelope JSON、attempts INT 默认 0、due_at 时间、可空 lease_id CHAR(36) 与 last_error VARCHAR(64) | 发件按 (case_no,event_type) 唯一；收件按命令及阶段校验，重复事件对比摘要，冲突另记 |
| 三库各自的 after_sale_conflict | 新增 | id BIGINT 自增主键，event_id CHAR(36)，reason VARCHAR(48)，digest BINARY(32)，trace_id VARCHAR(64) | 无默认 | 唯一 (event_id,reason,digest)，只保留可追溯字段 |

Order 锁 trade_order → order_fulfillment → after_sale，案件入口先定位不可变订单号再按序加锁。发货共用订单锁并锁读最新冻结事实。Payment 按支付号锁原流水，Inventory 锁 reservation 后按 SKU 升序锁 stock。回补验证每一行数量和上限 999999999，更新检查原版本和影响行数。每个服务的收件、事实、审计或流水及下一条发件同事务。约束冲突先回滚再查证，禁止吞异常。

## 查询与索引

| AC 与数据量 | 过滤、排序与分页 | 索引列顺序及理由 | 写入代价 | EXPLAIN 预期与实测 |
|---|---|---|---|---|
| 2001、2009，每单 0 至多次申请 | 当前冻结与本人历史 | guard_order_id 唯一，(order_id,id) 倒序，先校验订单归属 | 每次申请多两棵索引 | 点查或范围扫描，待实测 |
| 2015、2018，至少 21 案 | 后台状态及单号，每页 20 | (state,id)、(order_no,id)、case_no 唯一，全部走主键倒序 | 状态变化更新索引 | 取 21 条判下一页，待实测 |
| 2004、2008，每案多次动作 | 时间线、回执、发件轮询 | (case_id,id)、请求唯一键、(status,due_at,event_id) | 有额外写放大 | 核对发件领取范围和执行计划，待实测 |

## 脚本、迁移与回退

拟在各模块 src/main/resources/db/migration 增加 Order V6、Payment V2、Inventory V4。先备份并校验 V5/V1/V3 实际结构，按定义定位 stock_movement 原 CHECK 并在单条 ALTER 中替换，不猜约束名。隔离演练元数据锁、DDL 中断和旧读兼容，再申请日常迁移。无回填，新表最小授权，不重建 ES 或缓存。关闭新增申请后继续处理存量，不删审计、不收窄已含 RESTOCK 的约束。

## 验证证据

已静态对照订单 V5、支付 V1、库存 V1–V3。尚无 SQL、迁移或 EXPLAIN 实测。确认后在专用库验证唯一约束、并发、跨页、事务回滚和逐单核账。
