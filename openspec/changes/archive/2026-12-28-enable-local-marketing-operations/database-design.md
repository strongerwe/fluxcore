# MySQL 数据库设计 · 日常接入 v1

## 需求与数据归属

AC-1503 至 1506。Marketing 独占 fluxcore_marketing。12 月 28 日只读检查为 MySQL 8.4.13，库默认 utf8mb4 / utf8mb4_0900_ai_ci，数据库时区 SYSTEM，系统 UTC。现有 8 张表，无 marketing_grant_decision。User 仅提供在职员工身份，禁止跨库关联。

## 表、字段与约束

仅复用 [V3](../../../../fluxcore-marketing/src/main/resources/db/migration/V3__grant_decision.sql) 的 marketing_grant_decision，InnoDB、ascii_bin。下表 Java 类型为逻辑映射。

| 表与字段 | 变更 | 类型与长度 | 可空与默认值 | 业务含义及 Java 映射 |
| --- | --- | --- | --- | --- |
| id / staff_id | 新建 | BIGINT | 非空，前者自增，后者无默认 | 主键及操作人 long |
| request_id / event_id | 新建 | CHAR(36) | 非空无默认 | 请求及事件 String |
| revision / reason_code | 新建 | CHAR(64) / VARCHAR(32) | 非空无默认 | 核对版本与原因 String |
| decision / block_reason | 新建 | VARCHAR(12) / VARCHAR(48) | 前者必填，后者默认 NULL | String，CHECK 仅 ACCEPTED 无拒因或 REJECTED 有拒因 |
| accepted_event_id | 新建 | CHAR(36) STORED | 受理时取事件，否则 NULL | 生成列，只读 String |
| old_status / old_attempts / old_error | 新建 | VARCHAR(12) / INT / VARCHAR(64) | 前两项必填，错误默认 NULL | 前态 String、int、String |
| trace_id / decided_at | 新建 | VARCHAR(64) / DATETIME(6) | 非空无默认 | 跟踪 String、UTC LocalDateTime |

同员工同请求由 uk_request 唯一约束，同事件仅一次受理由 uk_accepted 保证。锁内复核授权、版本、前态与证据，条件更新原发件恰好一行并原子写入受理决定。拒绝不得重开发件。提交不明时只查询原回执。

## 查询与索引

| AC 与数据量 | 过滤、排序与分页 | 索引列顺序及理由 | 写入代价 | EXPLAIN 预期与实测 |
| --- | --- | --- | --- | --- |
| 1504，现有 SENT 4 条 | 状态过滤，先分页再关联 | 已有 ix_due(status,due_at,event_id) 倒序 | 无新增 | 预期范围扫描，隔离万行结果见[评审](../2026-12-28-design-marketing-message-intervention/review.md)，日常小表另记计划 |
| 1505，单次请求 | 员工和请求精确匹配 | uk_request(staff_id,request_id) | 每决定维护两个唯一键 | 预期至多一行，待测 |
| 1506，单事件最近 10 条 | 时间、主键倒序 | ix_history(event_id,decided_at,id) | 每决定维护一项历史索引 | 预期按事件倒扫，待测 |

[查询映射](../../../../fluxcore-marketing/src/main/resources/mapper/GrantDecisionMapper.xml) 超时 1 秒。隔离验证并发唯一性和查询计划，日常不为测计划造数。

## 脚本、迁移与回退

1. 核对连接实例、库名、表清单、应用有效角色及全局、库、表授权。确认营销 V1 基线及备份可在独立库恢复。现缺 [V2](../../../../fluxcore-marketing/src/main/resources/db/migration/V2__claim_audit_index.sql) 的 ix_claim_audit，V3 独立建表，当前入口不依赖增强对账。记录跳过 V2 的原因，若发现增强对账已开或迁移机制要求连续版本，暂停复评。
2. 查询与恢复均关闭，迁移身份在低峰设置有限元数据锁等待，核对长事务。仅缺表时执行原 V3 一次，超时或断连先查 SHOW CREATE TABLE、唯一键、检查约束、生成表达式和排序规则。等价跳过，漂移停办。DDL 隐式提交，无回填、缓存及 ES 重建。
3. 日常应用仅追加该表 SELECT，通过只读后再追加 INSERT。禁止新增 UPDATE、DELETE、DDL 或跨库权限。保留原授权差异供撤回。
4. 先停恢复和排空在途，再撤新增 INSERT。需退出只读时关闭入口与服务查询后撤新增 SELECT。保留表和历史，不执行删表、回灌或改写订单。

## 验证证据

已核对 ix_due 列序、现有表级权限及员工 1 在职 ADMIN。当前仅有发件状态统计，不能推断权益结果。备份试恢复、有效授权复查、V3 安装后结构与计划、回退均待批准后验证。
