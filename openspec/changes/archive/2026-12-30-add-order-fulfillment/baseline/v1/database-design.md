# MySQL 数据库设计 · v1

## 需求与数据归属

AC-1901 至 1908。Order 独占 fluxcore_order。2026-12-30 只读核查 MySQL 8.4.13，utf8mb4 / utf8mb4_0900_ai_ci，系统 UTC，会话 SYSTEM，应用连接指定 UTC。trade_order 共 11 单，5 单关闭，6 单符合拟定条件（NONE、REDEEMED 各 3）。仅为当前本地快照，不推断已实际寄送。

## 表、字段与约束

新增 InnoDB 表 order_fulfillment，以 trade_order.id 为输入主键及外键（限制删除）。除标注外均非空、无默认值。字符标识使用 ascii_bin，时间使用 UTC。

|字段|类型|映射与约束|
|---|---|---|
|order_id|BIGINT|Long，唯一整单，不向前端暴露|
|carrier|VARCHAR(16)|String，限定 SF、ZTO、YTO、JD|
|tracking_no|VARCHAR(40)|String，按接口规范化，UNIQUE(carrier,tracking_no)|
|shipped_at、shipped_by、ship_trace|DATETIME(6)、BIGINT、VARCHAR(64)|Instant、Long、String，数据库时间、已授权员工和追踪号，写入后不可变|
|received_at、received_by、receive_trace|DATETIME(6)、BIGINT、VARCHAR(64)|同上，可空默认 NULL，三者同时为空或同时存在，买家必须是订单本人，时间不早于发货|

两组字段即两条不可重复的成功审计，按动作展开时间线。无可编辑日志表。失败尝试仅记录动作、脱敏主体、结果与追踪号。主键、唯一键、承运商与签收组合 CHECK 在库约束，归属由锁内业务校验。Mapper 继承 BaseMapper，实体显式表名和 INPUT 主键，锁读、联表和条件更新使用 XML。

## 查询与索引

|AC 与规模|读取方式|预期与代价|
|---|---|---|
|1901–06，当前 11 单|order_no 唯一键查订单，按 order_id 左连接|单行主键探测，运单唯一键增加一次发货写成本|
|1906，构造至少 41 单|本人沿用 ix_owner(customer_id,id)，后台按订单 id 倒序，状态条件在 LIMIT 21 前执行|按键翻页，后台稀疏状态可能扫描较多行。验证 EXPLAIN ANALYZE 后决定是否另评索引，暂不新增订单表索引|

写入始终先锁订单，再按主键锁读履约行，签收 UPDATE 限 received_at IS NULL，影响行必须为 1。禁止覆盖写。唯一冲突退出事务后按本单查询复核，不跨单返回运单归属。

## 脚本、迁移与回退

拟在 [迁移目录](../../../../../../fluxcore-order/src/main/resources/db/migration/) V4 后增加 V5__order_fulfillment.sql。本次仅设计。先备份，检查实际 V1–V4、引擎、主键类型、同名表、历史订单分类和长事务。外键创建可能等待元数据锁，低峰限时，失败核实 DDL 实际结果，不盲重放。不回填、不修改旧单。合格历史单动态显示待发货，启用前复核历史范围。旧服务忽略新表。回退关闭写及入口，保留全部记录，恢复时先核账。若已有发货，回退期间人工暂停处理，禁止二次发货。

## 验证证据

仅完成版本与存量聚合核查。迁移、约束拒绝、并发、事务回滚、旧版兼容和执行计划均待隔离库验证。V4 搜索触发器只跟踪交易状态，履约不改该状态，无 ES 重建。
