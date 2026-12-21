# MySQL 数据库设计 · 购物车 v1

## 需求与数据归属

Cart 独占 fluxcore_cart，AC-001 至 006。沿用已有隔离实验 MySQL 8.4.13 基线，InnoDB、utf8mb4、utf8mb4_0900_ai_ci、UTC。实施前核实实例、时区与授权。无跨库外键，不复制用户资料、价格或库存。

## 表、字段与约束

均新增、NOT NULL，除注明外无默认。ID 和版本使用 BIGINT 对应 long。时间显式写入 DATETIME(3) 对应 Instant。

| 表与字段 | 类型与约束 | 用途 |
| --- | --- | --- |
| cart_header.customer_id、version | BIGINT 主键、BIGINT 默认 0 且非负 | 本人写锁和整车版本，空车不删除头 |
| cart_item.customer_id、sku_id | BIGINT，联合主键，customer_id 引用本库头 | 每位买家的同款最多一行 |
| product_id | BIGINT 正数，加入时由商品详情核验 | 对应 SPU，禁止同款换归属 |
| quantity、selected | SMALLINT 约束 1–99 对应 int，BOOLEAN 约束 0/1 默认 true | 当前数量和选择意向 |
| created_at、updated_at | DATETIME(3) | 修改时间与展示排序 |

外部查询在事务之外。首次写入头按主键插入或保留，锁本人头并比较版本，再查本人行、容量和总量。增量合并不覆盖已有勾选；绝对改量、勾选和移除仅操作本人行。成功包括同值赋值均将头版本加一，条件更新影响一行才提交。异常全部回滚。头保留防止旧请求在清空后复活。与外部状态有时间差，重新加载核实有效性。

## 查询与索引

| AC 与数据量 | 过滤、排序 | 索引与代价 | EXPLAIN |
| --- | --- | --- | --- |
| 001–006，每人 ≤20 行，拟造 1 万人 | 一致性快照取头及行，应用按更新时间倒序、SKU ID 升序 | 头 PK，行 PK(customer_id,sku_id) 支持前缀范围和单行定位，无额外排序索引 | 预期 const/ref，待测 |

## 脚本、迁移与回退

拟建 fluxcore-cart/src/main/resources/db/migration/V1__cart.sql，独立迁移身份检查同名对象和权限，新库无回填。运行身份仅头查询、新增、更新与行增删改查。关闭入口及路由后停用 Cart，保留表。首版不自动过期、不清空购买意向，不建 Redis 副本。

## 验证证据

当前仅静态设计。待验证同版本并发、删除后重放、首行竞争、锁超时回滚、20 行查询计划、进程重启恢复和不同账号相同 SKU 独立性。
