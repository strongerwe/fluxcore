# MySQL 数据库设计 · 地址簿 v1

## 需求与数据归属

AC-001 至 005。User 独占 fluxcore_user，承接 [V2](../../../../fluxcore-user/src/main/resources/db/migration/V2__customer.sql)。以已有隔离实验的 MySQL 8.4.13 为基线，拟用 InnoDB、utf8mb4、utf8mb4_0900_ai_ci、UTC。实施前核对实例及连接时区。

## 表、字段与约束

均新增，除特别说明外 NOT NULL、无默认。BIGINT 对应 Java long，字符串对应 String，时间统一 DATETIME(3) 对应 Instant。

| 表与字段 | 类型与约束 | 用途 |
| --- | --- | --- |
| address_book.customer_id | BIGINT 主键，同库外键 customer_account.id | 每人一行串行化写入 |
| address_book.version | BIGINT 默认 0，非负 | 集合版本，末条删除后仍保留 |
| address_book.default_id | BIGINT 可空默认 NULL | 唯一默认指针，由事务保证属于本人 |
| shipping_address.id、customer_id | BIGINT 自增主键、BIGINT 外键指向 address_book.customer_id | 禁止客户端指定所有者 |
| recipient、phone、province、city、district、detail | VARCHAR(40)、CHAR(11) ASCII、三个 VARCHAR(40)、VARCHAR(160) | 手机号归一，纯文本地址。禁止记录字段值 |
| created_at、updated_at | DATETIME(3) 显式赋值 | 新增、最后修改 |

首次写入按主键插入或保留原行，随后 FOR UPDATE 锁定本人地址簿，核对版本、归属和数量。首条强制默认，更新非默认项不改变默认。设默认只改一个指针。删除本人记录后，同事务内若删除默认则取剩余最小 ID 或 NULL。版本条件递增必须命中一行，任何失败整体回滚。不依赖多行布尔值。物理删除用户明确移除的地址，未来订单另存快照。

## 查询与索引

| AC 与数据量 | 过滤、排序 | 索引与代价 | EXPLAIN |
| --- | --- | --- | --- |
| 001–005，每人 ≤20，拟造 1 万人 | 一致性快照读取簿及本人行，ID 升序，应用将默认置顶 | (customer_id,id) 支持范围和最小 ID，写入多维护一棵树 | 预期 ref 或 range，待测 |

## 脚本、迁移与回退

拟在 fluxcore-user/src/main/resources/db/migration 添加 V3__shipping_address.sql。独立迁移身份核对重名、父键与元数据锁，无存量回填。运行身份仅授予簿查询、新增、更新和地址行增删改查。回退关闭入口和路由，保留数据，避免旧客户端覆盖。

## 验证证据

静态核对 V2 的消费者主键。待隔离库验证空簿并发新增、两个默认竞争、删除回滚、20 条边界、直接越权、版本永不重置及执行计划。仅用合成收件资料，本机不接入真实地址。
