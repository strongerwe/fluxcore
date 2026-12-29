# 隔离数据与索引对照 v1

## 需求与数据归属

AC-1601 至 1605。Marketing 独占实验营销库。沿用 [V1](../../../fluxcore-marketing/src/main/resources/db/migration/V1__marketing.sql) 和 [V3](../../../fluxcore-marketing/src/main/resources/db/migration/V3__grant_decision.sql)，仅 B、C 复用 [V2](../../../fluxcore-marketing/src/main/resources/db/migration/V2__claim_audit_index.sql)。目标 MySQL 8.4.13，开跑前记录实测版本、UTC 时间、库及表字符集与排序规则。各服务独立测试库和账号，离线按脱敏键核对。

## 表、字段与约束

| 表与字段 | 变更 | 类型与长度 | 可空与默认值 | 业务含义及 Java 映射 |
| --- | --- | --- | --- | --- |
| claim.state | 仅参与现有索引 | VARCHAR(12) | 非空，显式指定 | String，排队状态 |
| claim.accepted_at | 同上 | DATETIME(6) | 非空，显式指定 | UTC 受理时间，逻辑映射 Instant |
| claim.id | 同上 | CHAR(36) | 非空，显式指定 | String，同时间戳稳定排序 |

不新增列、约束或迁移。每个隔离活动按名额创建不同买家的领取，受理时间固定为到期前 300 秒，同一事务写入对应计数与原始 GrantBenefit 信封。按活动分批提交并校验数量，准备不完整则废弃该轮。正常交易、预热、历史与积压批次使用不同标识。

## 查询与索引

| AC 与数据量 | 过滤、排序与分页 | 索引列顺序及理由 | 写入代价 | EXPLAIN 预期与实测 |
| --- | --- | --- | --- | --- |
| 1602，万条历史加千条排队 | QUEUED、受理时间上界、同时间按 id 每页 50 | ix_claim_audit(state,accepted_at,id) 支持范围和稳定翻页 | 插入和状态变化维护索引 | B、C 预期范围访问，聚合另查扫描行数，待实测 |
| 1603，统一到期 | 状态、到期时间及事件号 | 既有 ix_due(status,due_at,event_id) | 各组相同 | 检查实际计划与锁等待，待实测 |

## 脚本、迁移与回退

每轮从同一合成基线新建实验库。应用启动前用迁移身份核对索引列序，V2 使用独立连接、5 秒锁等待，失败不降级继续。无存量回填。停止实验实例即可撤出，不在日常库执行 DDL、删除或重置数据。

## 验证证据

保存每组建表摘要、执行计划、快照与逐事件核账差异。实验尚未执行。
