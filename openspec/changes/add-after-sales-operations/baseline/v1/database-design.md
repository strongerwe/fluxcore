# MySQL 数据库设计 · v1

## 需求与数据归属

Order 独占处置回执。沿用 Order V6、Payment V2、Inventory V4 的收发件、冲突表和本域流水。每域使用本地事务，禁止跨库 JOIN。远端只返回采集时刻的事实，不能构成全局快照。

## 表、字段与约束

拟在 Order 下一可用迁移版本（当前预计 V7）新增 after_sale_recovery，InnoDB。以下均非空。

|字段|类型与约束|用途|
|---|---|---|
|id|BIGINT 自增主键|稳定分页|
|actor_id、request_id、request_digest|BIGINT、CHAR(36)、BINARY(32)，唯一(actor_id,request_id)|本人回执与规范请求比对|
|case_no、order_no、case_version|CHAR(34)、CHAR(34)、BIGINT|冻结决策时案件标识与版本|
|event_id、event_digest|CHAR(36) 唯一、BINARY(32)|每个原事件只受理一次，保留原载荷摘要|
|stage、reason、old_attempts|VARCHAR(16)、VARCHAR(32)、INT|取值按接口枚举，原次数至少 6|
|trace_id、accepted_at|VARCHAR(64)、DATETIME(6)|关联请求、UTC 受理时间|

标识符沿用原表 ASCII 二进制比较。记录只追加，应用仅 SELECT、INSERT。拒绝操作写安全审计日志，保留员工、TraceId、结果码与时间，不写正文。回执与旧发件同事务，任一失败整体回滚。新 Mapper 继承 BaseMapper，明确表与自增主键，定制锁及条件更新使用 XML。

## 查询与索引

|场景|拟用索引与验证|
|---|---|
|异常列表|状态与超时分支用 after_sale(state,updated_at,id)，DEAD 分支复用 outbox.ix_due，按 case_no 唯一键关联。合并重复案件，按案件 id 倒序，检查跨页、排序与高基数扫描|
|核查|复用案件号唯一、ix_number、各域发件(case_no,event_type)、收件 event_id、流水 case_no。按事件查冲突，库存 RESTOCK 的 source_id 为案号，CONFIRM 为订单号。核查库存流水索引成本|
|审计|唯一键查请求及事件；(case_no,id)、(order_no,id)、(stage,id) 支持筛选，无条件走主键。写成本为一次追加及索引维护|

## 脚本、迁移与回退

隔离库先核版本、备份及检查元数据锁，新增表和必要索引，授最小权限。DDL 中断核实已建对象后续做。先停写入口再停读入口，保留回执和审计，不回改发件、不删除表。日常迁移另行授权。

## 验证证据

待设计通过后用隔离 MySQL 验证 EXPLAIN、21 条跨页、双员工竞争、唯一键冲突、审计写入失败、提交断连和原事件不变性。未执行 DDL。AC-2101、2105–2110。
