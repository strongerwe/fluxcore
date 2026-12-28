# MySQL 数据库设计 · v1

## 需求与数据归属

AC-M05～10 由 Marketing 独占营销库。基线为 MySQL 8.4 InnoDB，沿用 V1 的 ascii_bin 标识符、UTC DATETIME(6)。不依赖 P1 的领取扫描索引或开关。实施时核验实例版本、排序规则、时区及迁移序号。

## 表、字段与约束

新增 marketing_grant_decision，仅追加，除标明外非空且无默认值。

|字段|类型与 Java 映射|含义|
|---|---|---|
|id|BIGINT AUTO_INCREMENT / Long|主键，内部排序|
|staff_id、request_id|BIGINT / Long、CHAR(36) / String|服务端员工与客户端请求，联合唯一|
|event_id、revision|CHAR(36)、CHAR(64) / String|目标与提交的证据摘要|
|reason_code、decision、block_reason|VARCHAR(32)、VARCHAR(12)、VARCHAR(48) / String|原因枚举、ACCEPTED 或 REJECTED，拒绝码仅拒绝时必填|
|accepted_event_id|CHAR(36) STORED / String 只读|按 decision 为 ACCEPTED 时取 event_id，否则 NULL。唯一，允许多次拒绝|
|old_status、old_attempts、old_error|VARCHAR(12)、INT、VARCHAR(64) / String、Integer、String|原调度状态、尝试数、可空脱敏错误码|
|trace_id、decided_at|VARCHAR(64)、DATETIME(6) / String、LocalDateTime|服务端追踪号与数据库 UTC 时间|

CHECK 限定决定与拒绝码组合。请求等价性比较 event_id、revision、reason_code，员工取令牌主体。唯一冲突须整笔回滚，在新事务按员工请求号及已受理事件复查，不能忽略插入失败。无跨库外键、无信封副本。应用只读写必要列，审计无修改删除接口，不自动清理受理凭据。

## 查询与索引

|场景|访问路径及写入代价|待验证|
|---|---|---|
|M05、06 万条历史|marketing_outbox.ix_due(status,due_at,event_id) 倒扫并限定 GrantBenefit，先限页再按主键与已有唯一键关联证据，无热表新索引|EXPLAIN ANALYZE 检查稀疏事件扫描量、临时表与超时，成本过高先收窄查询|
|M07～10|新表唯一键 (staff_id,request_id)、(accepted_event_id)，普通索引 (event_id,decided_at,id)。仅人工决定新增三棵二级索引维护成本|并发唯一冲突、回执点查、详情最近 10 条逆序|

按[主设计](design.md)锁序，在事务内更新原行并追加决定，条件更新或插入非 1 全回滚。保持事件唯一键及 Inbox 唯一键不变。Mapper 继承 BaseMapper，实体显式映射表和主键，生成列不参与写入，定制 SQL 放同名 XML。

## 脚本、迁移与回退

拟在 fluxcore-marketing/src/main/resources/db/migration 下新增 V3__grant_decision.sql，提交前复查版本。仅新建表，无回填，预检同名表、DDL 权限和元数据锁。先隔离迁移再部署，旧应用兼容。关闭写入后保留表和唯一键，禁止删审计或还原旧发件状态。无缓存或 ES 重建。

## 验证证据

仅静态核对 V1、V2 迁移与 GrantAuditMapper.xml。新 DDL、执行计划、锁等待和回滚注入尚未实测。
