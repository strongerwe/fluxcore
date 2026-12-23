# 本域投影发件箱 v1

AC-604、605。本机 MySQL 8.4.13，两库 utf8mb4 / utf8mb4_0900_ai_ci，系统 UTC，时间显式使用 UTC。拟在 Product 的 db/migration/V2__search_outbox.sql 和 Order 的 db/migration/V4__search_outbox.sql 各增加独立 search_outbox。仅设计，未生成迁移。旧订单发件箱按订单号和事件类型唯一，无法容纳同一订单多次同类快照。

| 字段 | 类型及 Java 映射 | 约束及用途 |
| --- | --- | --- |
| id | BIGINT AUTO_INCREMENT / long | 主键，正数，用作本域文档版本 |
| entity_id | BIGINT / long | 非空，SPU 或订单内部主键 |
| event_id | CHAR(36) ascii_bin / String | 非空唯一 UUID，重试不换号 |
| payload | JSON / JsonNode | 非空，最小快照，不含地址、电话、令牌 |
| status | VARCHAR(12) / String | 非空默认 PENDING，限定 PENDING、SENDING、SENT、DEAD |
| attempts、due_at | INT / int、DATETIME(6) / LocalDateTime | 非空，默认 0 和当前时间，次数非负，租约到期可回收 |
| lease_id | CHAR(36) / String | 可空默认 NULL，防旧工作线程覆盖新回执 |
| created_at | DATETIME(6) / LocalDateTime | 非空默认当前时间 |

- 同事务先锁本域父行再生成快照并插入。商品上下架、名称、分类或品牌关联、SKU 有效性和价格变化均锁 SPU。订单创建及所有可见状态变化锁订单。回填遵循同一规则，不能先读旧值后分配高版本。回滚允许跳号，禁止截表重置。事件内携带本行 id 为 revision，跨实体不推断提交顺序。
- 按 (status,due_at,id) 分状态取到期行，每批最多 100，短事务锁定及认领，提交后发 MQ。按 id、状态和租约条件更新并核对一行。另建 (entity_id,id) 支持最新版本检查。代价为额外快照与索引写入，首版保留历史。按预计 1 万实体、10 万事件做 EXPLAIN ANALYZE，预期取批范围扫描，核对可按实体定位，尚未实测。
- 先核对库和迁移版本、同名表及容量，再建表并启用所有写端，按主键分批回填，短事务避开高峰。回填失败从上一个完成批次重新扫。首版不做物理删除。进度按订单左连接最新版本，分批比对 ES 可见版本，无事件视作未同步。回退关闭搜索入口和投递，保留表、消息和索引，恢复后全量核对。
