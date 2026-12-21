# MySQL 数据设计 · v1 草案

## 需求与数据归属

Marketing 独占新库 fluxcore_marketing，Order 独占 fluxcore_order，仅靠服务调用和消息协调。禁止跨库 JOIN、外键或直接更新。拟沿用 P1 本机 MySQL 8.4.13 基线，实施前重查版本、排序规则和会话 UTC。业务表 InnoDB、utf8mb4_0900_ai_ci；编号、枚举及摘要用 ascii_bin。时间 DATETIME(6) ↔ Instant，BIGINT ↔ long，INT ↔ int，外部数值 ID、版本号序列化为十进制字符串。UUID 为小写 CHAR(36)，订单号 CHAR(34)。金额均为非负 BIGINT 分。以下 ? 表示可空，未标默认值的字段由应用显式写入，其他均非空。

## 营销 V1 表、字段与约束

| 表 | 核心字段及约束 |
| --- | --- |
| campaign | id UUID 主键；kind VARCHAR(12) FLASH/COUPON，title VARCHAR(60)，stage VARCHAR(12) DRAFT/PUBLISHED/STOPPED，start_at、end_at，quota INT 1～100000，queued、issued INT 默认 0，version BIGINT 从 1 起，epoch BIGINT 默认 0，gate VARCHAR(12) 默认 COLD，creator_id、editor_id BIGINT，created_at、updated_at、published_at?、stopped_at?。CHECK 两计数非负且和不超 quota，start_at < end_at。运营版本与发放计数分离 |
| campaign 的规则列 | FLASH 必填 product_id?、sku_id? BIGINT、sale_cent?，COUPON 必填 threshold_cent?、reduction_cent?、use_until?。CHECK 互斥，秒杀价正数，0 < 面额 ≤ 门槛，use_until > end_at。发布后规则不可改，停止发放不改变冻结的 rule_version BIGINT?（发布版本） |
| operation_receipt | PK(staff_id BIGINT,request_id UUID)，action VARCHAR(16)，campaign_id UUID，request_hash CHAR(64)，result_version BIGINT，trace_id VARCHAR(64)，created_at。写入与操作同事务，忽略字段顺序后计算摘要；同键同参返回原编号和结果版本。读取前重新授权 |
| claim | id UUID PK，campaign_id UUID、customer_id BIGINT 唯一组合；state VARCHAR(12) QUEUED/GRANTED/FAILED，reason VARCHAR(40)?，token UUID、epoch BIGINT、trace_id VARCHAR(64)、accepted_at、finished_at?。只在已受理时创建；拒绝不占名额 |
| benefit | id UUID PK，claim_id UUID 唯一，UNIQUE(customer_id,campaign_id)，rule_version BIGINT，kind VARCHAR(12)，issued_at、expires_at，state VARCHAR(12) AVAILABLE/LOCKED/USED，holder_order_no?，version BIGINT 从 1 起。EXPIRED 为 AVAILABLE 且到期的读时状态。LOCKED/USED 必有持有单，解锁匹配原单后才清空 |
| benefit_binding | order_no PK，benefit_id UUID，customer_id BIGINT，hold_command_id UUID 唯一，state VARCHAR(12) HELD/REJECTED/RELEASED/REDEEMED，reason VARCHAR(40)?，hold_digest CHAR(64)?，version BIGINT，created_at、updated_at。提前释放先建 RELEASED 行，允许同一权益多个历史订单，不允许同时持有 |
| marketing_outbox | event_id UUID PK，aggregate_id VARCHAR(64)、event_type VARCHAR(40) 联合唯一，envelope JSON，status VARCHAR(12) 默认 PENDING，attempts INT 默认 0，lease_id UUID?，due_at、created_at，last_error VARCHAR(64)?。GrantBenefit 以领取号聚合，结果以订单号聚合 |
| marketing_inbox、Order 的 order_benefit_inbox | 各库独立，event_id UUID PK，aggregate_id VARCHAR(64)，event_type VARCHAR(40)，command_id UUID，digest CHAR(64)，envelope JSON，received_at。UNIQUE(aggregate_id,event_type)，处理与去重同事务；拒绝或提前释放后迟到的锁请求不产生相反结果 |
| trade_message_conflict | Marketing 采用 [Order V2](../../../fluxcore-order/src/main/resources/db/migration/V2__payment.sql) 同等冲突结构，增加 aggregate_id VARCHAR(64) 以查领取号；Order 复用现有表。原事件、摘要、原因唯一，不存令牌 |

锁顺序：先活动再领取，或先订单绑定再权益；每条消息仅做一种本地用例。先认领事件 ID，再锁业务行；任何超时整体回滚。发放条件更新与计数同事务。读规则走冻结版本，运营停止不使既有领取失效。

## Order V3 增量

- order_preview.snapshot 的 JSON 扩展可选 promotion，含 benefitId、campaignId、kind、title、ruleVersion、expiresAt、subtotalCent、discountCent。保持原地址、商品行与预览消费语义，旧 JSON 缺字段按无优惠。
- trade_order 新增 promotion JSON?、benefit_state VARCHAR(16) 默认 NONE、benefit_review BOOLEAN 默认 false。库存用原 stock_state。权益状态 NONE / HOLDING / HELD / REJECTED / RELEASING / RELEASED / REDEEMING / REDEEMED。普通单无快照，优惠单写完整不可变快照。新增关闭原因 BENEFIT_REJECTED（原 VARCHAR(32) 足够）。amount_cent 永远是应付，order_line 保留原价，不重复扣优惠。无优惠历史单从原金额还原小计。前端按原响应无 promotion 兼容。
- order_outbox 保留原 UNIQUE(order_no,event_type)，新增三种命令，事件 ID 不变。新增 order_benefit_inbox 独立于库存版本。订单处理只锁本库订单。不修改 payment_ledger、stock 或购物车版本。

## 查询与索引

| AC 与验证规模（计划） | 查询、索引与成本 | 预期执行计划 |
| --- | --- | --- |
| 101～105，1 万活动 | 后台按类型 (kind,created_at,id) 倒序；商城 (kind,stage,end_at,id) 正序筛发布且未结束，商品页附加 (sku_id,stage,end_at,id)。游标含时间与 ID，最多 20 项。标题不模糊匹配 | range，详情 PRIMARY const；三组索引增加发布写成本 |
| 106～109，10 万领取 | 领取唯一键查本人；(customer_id,accepted_at,id) 倒序历史，(campaign_id,state,accepted_at,id) 查最老等待与计数，权益 (customer_id,issued_at,id) 倒序；按类型时追加 (customer_id,kind,issued_at,id)，可用状态读时派生 | const/range，状态变化更新队列索引；热点以等待时长实测 |
| 110～114，10 万订单 | 绑定按 PK；Outbox(status,due_at,event_id) 扫到期；订单 (benefit_state,updated_at,id) 扫超时。更新状态增加二级索引维护 | const/range，限制每批 50，检查回表及扫描行数 |

游标为不透明编码，校验结构、过滤条件和排序边界，不能替代本人过滤。所有计划均待 EXPLAIN ANALYZE 与并发实测，无现成性能结论。

## 脚本、迁移与回退

拟用 fluxcore-marketing/src/main/resources/db/migration/V1__marketing.sql 和 fluxcore-order/src/main/resources/db/migration/V3__order_benefit.sql。此轮无 SQL 文件、建库或授权。上线前检查版本号冲突、旧库约束、重复键、历史 JSON、DDL 元数据锁和备份恢复；隔离库先跑空库及旧库升级。应用账号仅限本库表所需 SELECT、INSERT、UPDATE，无 DDL、跨库及批量删除权限。Redis 独立前缀和最小 ACL，预热从本库重建，无 ES 变更。曾写入新状态后只关闭新写入，保留兼容消费者、核对与历史读，禁止直接删表回滚。

## 验证证据

实施后保留版本、约束失败样例、执行计划、并发计数、故障前后对账及恢复记录。静态依据为 [Order V1](../../../fluxcore-order/src/main/resources/db/migration/V1__order_checkout.sql)、V2 和 [P1 核对报告](../archive/2026-12-21-verify-trade-reliability/review.md)。未连接或修改日常库。
