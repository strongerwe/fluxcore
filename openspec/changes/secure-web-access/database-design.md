# 后台账号数据库设计 v2 · 待评审

## 数据归属与环境

User 独占新逻辑库 `fluxcore_user`，负责员工身份、密码哈希、角色、启停、版本与审计，对应 AC-001、AC-005 至 AC-012。Auth 仅调用受保护的内部认证接口，不能读取表或获取密码哈希。2026-12-18 本机只读查询结果为 MySQL 8.4.13、utf8mb4、utf8mb4_0900_ai_ci、时区 SYSTEM（系统 UTC），未发现以 fluxcore 开头的逻辑库。不得复用 Nacos 库。应用使用仅有本库所需读写权限的独立账号，初始化脚本单独执行。

## 表与约束

两表使用 InnoDB。字段默认非空，时间按 UTC 写入。下列为设计，尚未执行建库、建表或播种。

| 表 | 字段及 MySQL 类型 | 约束与用途 |
| --- | --- | --- |
| staff_account | id BIGINT AUTO_INCREMENT，login VARCHAR(64)，password_hash VARCHAR(255) | id 主键映射 Long，作为令牌 sub 的字符串来源；登录名限定小写 ASCII 字母、数字、下划线和连字符，规范化后唯一。使用 Spring PasswordEncoder 自适应哈希，禁止返回哈希 |
| staff_account | role_code VARCHAR(16)，enabled BOOLEAN，session_version BIGINT，row_version BIGINT | CHECK 仅接受 ADMIN、READ_ONLY，默认 READ_ONLY；启用状态默认 true，版本默认 0。角色更新推进 row_version，停用额外推进 session_version |
| staff_account | created_at、updated_at DATETIME(3) | UTC 时间，映射 LocalDateTime |
| staff_audit | id BIGINT AUTO_INCREMENT，actor_id BIGINT，target_id BIGINT，action VARCHAR(32)，trace_id VARCHAR(64)，created_at DATETIME(3) | 主键和关联 ID 映射 Long；记录创建、角色与状态变化，初始化使用系统操作者标识 |
| staff_audit | before_state、after_state JSON | 仅存角色及启用状态，创建时 before_state 可空。不记录凭据 |

第一版每人一个角色，权限矩阵由程序定义。修改角色或启用状态时，在单个事务内按固定 ID 顺序锁定操作者和目标行，核对操作者当前版本、启用状态与角色，禁止自降级或自停用。按预期 row_version 条件更新，竞争失败返回 409。该规则使两名管理员互相停用时，后取得锁的一方失去写权限。写审计失败则整个操作回滚。

## 查询与索引

- 登录与按登录名精确查询使用唯一索引 uk_staff_login(login)，主动处理并发重名。列表按主键倒序，页大小 1–50，不支持任意排序字段。
- 请求鉴权按主键单行查询，不缓存旧角色。审计按 (target_id, created_at) 建联合索引，以一次索引写入换取按目标回查。首版按千人规模验证，执行计划待实测。
- 预期 EXPLAIN 单账号查找命中 PRIMARY 或 uk_staff_login，列表走主键。上线前验证重复登录名、并发修改、互相降级、审计回滚、停用再启用和重启后数据读取。

## 初始化与回退

实施时在 `fluxcore-user/src/main/resources/db/migration/` 编写版本化 V1 脚本，先检查同名库表和版本，再在本地独立库验证。初始化管理员使用显式的一次性引导流程，从本地私有配置读取初始凭据，库中已有账号时禁止自动重置或提权。关闭引导后复测重复启动。凭据不进入 Git、日志、截图或演示文档。

本次未引入迁移框架。回退应用时先停止人员写入，保留库表与审计，不自动删库。恢复或破坏性变更需单独授权。
