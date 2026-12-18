# 消费者目录设计草案

## 需求与数据归属

AC-001 至 AC-005 由 User 独占 fluxcore_user。拟沿用 MySQL 8.4、InnoDB、utf8mb4、UTC 与独立迁移身份。实际版本、排序规则和连接时区在迁移前再次核对。消费者永远不写 staff_account，不复用员工的角色和审计约束。

## 表、字段与约束

拟增 customer_account，所有列非空。

| 字段 | 类型和默认 | 约束与 Java 映射 |
| --- | --- | --- |
| id | BIGINT 自增 | 主键，Java long，API 正整数字符串 |
| login | VARCHAR(64) | utf8mb4_0900_bin，去两端空白、小写后 3–64 位 ASCII 字母数字及下划线、连字符，唯一 |
| display_name | VARCHAR(64) | 去空白非空，1–64 码点 |
| password_hash | VARCHAR(255) | Argon2id 编码，独立随机盐，禁止截断 |
| enabled | BOOLEAN 默认 TRUE | 只允许 0 或 1 |
| session_version | BIGINT 默认 0 | 非负，停用推进，启用不回退 |
| created_at、updated_at | DATETIME(3) | 显式 UTC 写入，返回 Instant |

仅注册写入，暂不开放资料修改。密码按员工密码基线检查长度、常见弱口令和哈希，不裁剪。事务外计算哈希，插入靠唯一键裁决竞争。仅唯一登录名冲突映射为注册失败，禁止先查后写作为并发保护。失败回滚，结果未知时先尝试登录，不自动重发。

## 查询与索引

AC-001、003 在独立测试库用千条虚构记录验证规范化登录名唯一索引与主键等值查找。每次插入维护主键和一条唯一二级索引。预期各定位一行，EXPLAIN 待实测。密码比对后在新主库查询中复核最初会话版本，禁用账号不放行。

## 脚本、迁移与回退

批准后按届时最新版本在 fluxcore-user/src/main/resources/db/migration 下新增脚本。仅允许新建空表；若已有同名对象或存量消费者则停止核对。运行身份仅按需授予该表 SELECT、INSERT。先迁移再开启入口，回退先禁用入口和客户端，保留表与记录。无跨库事务、回填或 ES 投影。

## 验证证据

当前仅静态设计。未执行 DDL、授权或写库。待验证约束、权限、并发、执行计划和重启持久性。
