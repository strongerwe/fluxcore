# MySQL 数据库设计 · 库存 v1 草案

## 需求与数据归属

AC-001 至 AC-009、AC-012。仅 Inventory 使用 fluxcore_inventory，无跨库联表和外键。沿用本机 MySQL 8.4.13，拟用 InnoDB、utf8mb4、utf8mb4_0900_ai_ci，外部标识用 ascii_bin，连接会话 UTC。实施前核实实例与会话变量，当前未建库。

## 表、字段与约束

均为新增。除注明外非空、无默认，ID 用正 BIGINT 映射 Long，流水号自增，数量 INT 映射 Integer，计算先提升为 long。时间 DATETIME(6) 映射 UTC Instant，显式赋值。状态 VARCHAR(24) 映射枚举并 CHECK。UUID 用 CHAR(36)，业务标识 VARCHAR(64)，规范请求摘要 BINARY(32)，JSON 映射独立快照对象。

| 表与字段 | 约束与用途 |
| --- | --- |
| stock | sku_id 主键，product_id 不可变，on_hand、reserved、version BIGINT 版本从 1 起，updated_at。两项数量均为 INT。CHECK 0 ≤ reserved ≤ on_hand ≤ 999999999。可用量只计算不落列 |
| adjustment_receipt | staff_id + request_id(UUID) 联合主键，request_hash、result(JSON，含流水号及变更后余额)、created_at。事务先插入占位，result 允许 NULL 仅限事务内，提交前必须填满 |
| stock_movement | id 主键，sku_id、version、kind、before_on_hand、before_reserved、after_on_hand、after_reserved、actor、reason VARCHAR(200)、source_id、trace_id、created_at。唯一 (sku_id,version)。人工来源为请求号，系统来源为订单号，经办人标识区分员工与系统。初始前值均 0 |
| reservation | order_id 主键，state、version、updated_at、lines_hash（提前释放时允许 NULL）、reason VARCHAR(200)。插入事务内临时状态 NEW 后锁定，同单串行，不提交 NEW |
| reservation_line | (order_id,sku_id) 主键，quantity 正整数，上限同余额。包含拒绝单原始明细，提前释放无明细 |
| command_receipt | command_id(UUID) 主键，order_id、kind、request_hash、result JSON、created_at。回执占位同人工表，冲突命令另记告警，不覆盖原记录 |
| inventory_outbox | event_id(UUID) 主键，aggregate_type、aggregate_id、aggregate_version BIGINT、event_type、envelope JSON、status、created_at。唯一 (aggregate_type,aggregate_id,aggregate_version)，每次聚合迁移一条，初始 PENDING |

同一事务依次取得回执、订单头（仅订单命令）、按数值升序逐个主键锁定 SKU。READ COMMITTED 下查无行不能代替唯一约束，建账依靠主键竞争。回执唯一冲突先结束事务再读取已提交结果。锁超时、死锁、回执未填、更新行数异常或任何插入失败均整体回滚。无自动重试。流水与回执首版不清理。

## 查询与索引

| AC 与假设规模 | 路径与索引 | 代价及验证预期 |
| --- | --- | --- |
| 001–004、008，1 万 SKU | stock 主键点查，回执联合主键 | 每次更新一行，预期 const |
| 002，10 万流水 | (sku_id,id) 按 id 倒序，beforeId 排他，取 21 返 20 | 两个二级索引维护成本，预期 range/ref，无全表排序 |
| 005–007，1 万订单 | 订单头主键、明细主键左前缀、事件唯一键 | 每行写流水，整单一事件。对账按订单分段汇总，离线扫描 |

## 脚本、迁移与回退

拟在 fluxcore-inventory/src/main/resources/db/migration/V1__inventory.sql 建新表，沿用版本化 SQL，不引入迁移工具。检查库名、权限、同名表和备份后人工执行，记录校验和。DDL 可能部分成功，异常停止并比对结构，无旧数据回填。关闭入口和命令处理，保留全部表及待核事件，禁止删表回退。不建缓存或 ES 投影。

## 验证证据

仅静态设计。隔离 MySQL 中复核 CHECK、唯一冲突、死锁回滚和 EXPLAIN ANALYZE。按一致性快照检查每款版本连续、流水末值等于余额、预占量等于 RESERVED 明细汇总、无空回执、每次有效迁移均有事件。计划及实测数据待实施。
