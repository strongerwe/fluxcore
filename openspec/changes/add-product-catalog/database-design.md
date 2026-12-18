# Product 数据库设计 v1 · 待评审

## 归属与现场

2026-12-18 只读检查本机 MySQL 8.4.13。服务端 utf8mb4、utf8mb4_0900_ai_ci，SYSTEM 跟随 UTC，未发现 fluxcore_product。拟由 Product 独占该库，InnoDB，时间显式 UTC。下述表、索引和授权均未创建。其他服务只持有 ID 或必要的交易快照。

## 表、字段与约束

所有表 id 为 BIGINT 正数自增主键，Java long，对外返回十进制字符串。所有列非空，除下述默认值外由应用显式写入。四张业务表共享 code VARCHAR(32) 唯一、created_at 和 updated_at DATETIME(3) 对应 Instant。code 使用 ASCII 大写字母、数字、短横线、下划线，长度 2–32，创建后不可改，按表独立唯一。SKU 在全库 SKU 范围内唯一。类目、品牌和 SPU 各有 version BIGINT 默认 0，范围 0 至 9007199254740991，对外为整数。SKU 随所属 SPU 版本更新。

| 表 | 其余列 | 用途与约束 |
| --- | --- | --- |
| category、brand | name VARCHAR(64)，enabled BOOLEAN 默认 TRUE | 两表分别按 name 唯一。名称先去首尾空白并转 NFC，按库排序规则比较。enabled 限 0 或 1 |
| product_spu | name VARCHAR(120)，category_id、brand_id BIGINT，status VARCHAR(12) 默认 DRAFT | 外键指向本库类目和品牌，限制删除。状态限 DRAFT、ONLINE、OFFLINE，名称允许重名 |
| product_sku | spu_id BIGINT，specs JSON，spec_key VARBINARY(768)，price_cent BIGINT，enabled BOOLEAN 默认 TRUE | 外键指向 SPU，唯一 (spu_id,spec_key)。price_cent 使用 Java long，限定 1 至 999999999，人民币分。enabled 限 0 或 1 |
| product_audit | target_type VARCHAR(16)，target_id、actor_id、version BIGINT，action VARCHAR(16)，trace_id VARCHAR(64)，changes JSON，created_at DATETIME(3) | 唯一 (target_type,target_id,version)。类型 CATEGORY、BRAND、SPU。记录 CREATE、EDIT、PUBLISH、UNPUBLISH 和实际字段差异，含 SKU ID 与变更前后价格。员工 ID 无跨库外键，禁止保存令牌或请求原文 |

**规格唯一性**　每款含 1–100 条 SKU，包含停用行。规格对象含 0–3 对字符串，键 1–16、值 1–32 个 Unicode 码点。拒绝空白、控制字符、重复 JSON 键和规范化后重名键。去两端空白并转 NFC，区分大小写。按键的 UTF-8 无符号字节序排列，每个键和值均以两字节大端字节长度加 UTF-8 内容拼接，最长 588 字节。空对象编码为空字节串，对应无规格的唯一 SKU。相同组合调换输入顺序仍冲突，含分隔符的不同组合不会发生拼接歧义。新增行和停用行同样受唯一约束。

## 事务和冲突

1. 创建按表内唯一 code 防重。名称或编码冲突 409，单次请求内的重复 SKU、规格维度不一致或非法价格 400。创建结果未知先按 code 查证，重提相同 code 也不新建第二份。
2. 使用 READ COMMITTED 写事务。编辑先预读旧引用，再按 category → brand → SPU → SKU 的顺序锁定新旧相关行，同类按 ID 升序。锁后重读 SPU，引用或版本变更即回滚并返回 409。类目或品牌停用先锁自己，再以当前读检查 ONLINE 引用。上架也先锁对应引用，避免停用与发布同时通过。
3. 校验最终所有行及上架条件，复核操作者权限。按 ID、原版本、原状态条件更新，受影响行必须等于预期。每次有效操作推进一次版本并插入一条审计，创建记版本 0。无变化不写审计。唯一键冲突、审计异常、锁超时全部回滚。超时返回 503，禁止自动重放。
4. 读列表及计数在同一只读一致性快照内完成。Mall 统一关联启用的类目和品牌，限制 ONLINE 且存在启用 SKU。先分页 SPU，再按当页 ID 批量取最低价，禁止直接分页 SKU 联表结果。详情使用同一可见条件，不暴露下架数据。

## 索引与验证计划

| 场景和拟测规模 | 索引与查询 | 成本和待实测项 |
| --- | --- | --- |
| AC-001，千条类目或品牌 | code 和 name 各自唯一。SPU 建 (category_id,status,id)、(brand_id,status,id) | 停用检查按前缀定位，改名维护唯一索引 |
| AC-002、003，十万 SKU | SKU 唯一 code 与组合键，(spu_id,enabled,price_cent) | 最低价按前缀查，改价有二级索引写入成本。审计按目标和版本回查 |
| AC-004、005，万条 SPU | (status,id) 支持商城按 id 倒序分页；后台无过滤按主键倒序。名称按字面包含，转义通配符 | 包含搜索和深分页可能扫描多行，不承诺名称索引加速。采集 EXPLAIN ANALYZE 实际行数、排序和 P95 |

## 迁移与回退

批准后拟新增 fluxcore-product/src/main/resources/db/migration/V1__product_catalog.sql。迁移前重新检查实例、库名、排序规则、严格模式、权限及备份，发现同名对象停止核对。独立迁移身份按依赖顺序建表，核对约束和脚本校验和。运行账号只读写四张业务表所需列，审计仅 INSERT，不授予 DELETE 或 DDL。无回填、缓存或索引投影重建。失败时关闭入口并保留现场，逐表核对已提交 DDL。未验证实际执行计划、权限、并发或回滚。
