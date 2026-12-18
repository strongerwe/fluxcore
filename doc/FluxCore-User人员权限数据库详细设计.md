# User 人员权限数据库详细设计

**M1 · v3.1 配套评审稿**　[总体设计第 6 节](FluxCore-认证中心与用户权限体系总体设计方案.md) · [Admin 契约](api/admin.md) · [OpenSpec v2 对照稿](../openspec/changes/archive/2026-12-18-secure-web-access/database-design.md)

首版建议只建两张表。每名员工在 `staff_account` 中只有一个当前角色，`staff_audit` 记录每次已提交的人员变更。两个版本号解决不同问题，角色调整后原令牌按新权限继续使用，停用后原令牌永久失效。本文不授权建库或迁移。

本轮[数据库专项评审](#8-数据库专项评审)给出修订依据和待实测场景。

## 1. 需求与数据归属

- User 独占 `fluxcore_user`。Auth 通过内部接口验证密码与会话版本，负责签发、内省和撤销令牌。Auth、Gateway、Mall 均无本库凭据。消费者、授权码、登录会话、令牌、登录失败计数不入这两张表。
- 依据 v2 已记录的本机环境设计，MySQL 8.4.13、InnoDB、utf8mb4、默认排序规则 utf8mb4_0900_ai_ci、系统 UTC。本次未连接实例。迁移前复核实际版本、严格模式、约束、库表清单与连接时区。所有连接显式使用 UTC。
- 单一员工主键对应 `staff:<id>`，不能通过同名账号关联商城。Java 使用有符号 Long，外部 id 按正十进制字符串传递。两个版本均从 0 开始，API 只公开 rowVersion。建议将对外数值版本限制在 JavaScript 安全整数范围内，达到上限时阻止递增并告警，禁止回绕。
- 设计覆盖 AC-001、003–013，AC-013 为总体稿新场景。与 v2 相比补齐 display_name、EDIT_PROFILE、可空的系统操作者、审计索引和初始化互斥。批准后再同步到变更目录的 database-design.md。

## 2. 表、字段与约束

两张表及以下字段均为拟新增。NN 表示非空，未给默认值时由写入方显式提供。所有 DATETIME(3) 对应 UTC LocalDateTime，输出时转换为带 Z 的时间串。一次事务的业务变更和审计共用同一毫秒时间，先后关系由版本和主键判定。

### 2.1 staff_account 员工账号

| 字段 | MySQL 类型 | 空值与默认 | Java 映射与约束 |
| --- | --- | --- | --- |
| id | BIGINT | NN，自增 | Long，主键，不复用 |
| login | VARCHAR(64) | NN | String，唯一且不可改。去首尾空白、按 Locale.ROOT 小写化，校验 `^[a-z0-9_-]{3,64}$`，拒绝非 ASCII 原始登录字符 |
| display_name | VARCHAR(64) | NN | String，去首尾空白后 1–64 个 Unicode 码点，允许重名 |
| password_hash | VARCHAR(255) | NN | String，仅内部验证使用，含算法标识、参数、盐及摘要 |
| role_code | VARCHAR(16) | NN，READ_ONLY | 枚举字符串，CHECK 限 ADMIN、READ_ONLY |
| enabled | BOOLEAN | NN，1 | Boolean，CHECK 限 0、1 |
| row_version | BIGINT | NN，0 | Long，CHECK 取值 0 至 9007199254740991，禁止客户端指定新值 |
| session_version | BIGINT | NN，0 | Long，CHECK 非负，服务内部比对 |
| created_at | DATETIME(3) | NN | LocalDateTime，创建时固定 |
| updated_at | DATETIME(3) | NN | LocalDateTime，仅实际修改时更新 |

login、role_code、action、trace_id 建议采用区分大小写且不忽略尾空格的 utf8mb4_0900_bin。服务端统一规范化并校验，数据库通过唯一键、非空及枚举、范围检查兜底。显示名按规范化后的精确值判断变化，避免默认排序规则忽略大小写。密码原文保持不变。

### 2.2 staff_audit 变更审计

| 字段 | MySQL 类型 | 空值与默认 | Java 映射与约束 |
| --- | --- | --- | --- |
| id | BIGINT | NN，自增 | Long，主键 |
| actor_id | BIGINT | 可空 | Long，外键指向账号。仅 BOOTSTRAP 为空 |
| target_id | BIGINT | NN | Long，外键指向账号。创建后使用真实生成的 ID |
| action | VARCHAR(32) | NN | 枚举字符串，CHECK 限下表六个动作 |
| before_state | JSON | 可空 | 受限快照对象，只有引导和新建时为 SQL NULL |
| after_state | JSON | NN | 受限快照对象，禁止 JSON null |
| trace_id | VARCHAR(64) | NN | String，使用服务校验或生成的 TraceId，引导也生成。不可用作幂等键 |
| created_at | DATETIME(3) | NN | LocalDateTime，写入后不可更改 |

两个外键均指向 staff_account.id，省略 ON UPDATE 和 ON DELETE 子句，使用 InnoDB 默认拒绝修改被引用主键或删除关联账号的行为。actor_id 还用于 CHECK，避免叠加显式外键引用动作。参见 [MySQL CHECK 限制](https://dev.mysql.com/doc/refman/8.4/en/create-table-check-constraints.html)及[外键默认行为](https://dev.mysql.com/doc/refman/8.4/en/create-table-foreign-keys.html)。

跨列 CHECK 必须显式判断 SQL NULL，避免条件结果为 UNKNOWN 时绕过约束。BOOTSTRAP 要求 actor_id 为空，其余动作要求非空。BOOTSTRAP、CREATE 要求 before_state 为 SQL NULL，其余动作要求非空且 JSON 类型为 OBJECT。after_state 始终非空且为 OBJECT。空对象仍需由服务按下表验证必填键和值。User 按动作构造白名单对象，禁止序列化整行、请求体或令牌。运行账号对审计表仅可追加，核验使用独立只读身份。

| 动作 | 前后快照白名单 | 账号变化 |
| --- | --- | --- |
| BOOTSTRAP | 仅后值 role、enabled、rowVersion | 首个 ADMIN，启用，两个版本均为 0 |
| CREATE | 仅后值 role、enabled、rowVersion | 默认 READ_ONLY，允许管理员显式指定 ADMIN |
| EDIT_PROFILE | 前后各含 rowVersion，另在后值记录 changedFields 为 ["displayName"] | 仅显示名变化，行版本加 1，不复制人员姓名 |
| CHANGE_ROLE | 前后各含 role、rowVersion | 行版本加 1，会话版本不变 |
| DISABLE | 前后各含 enabled、rowVersion | 行版本与会话版本各加 1 |
| ENABLE | 前后各含 enabled、rowVersion | 只增加行版本，绝不恢复旧会话版本 |

显示名审计可证明修改人、时间、对象和字段，无法还原旧姓名。若有历史还原需求，需先决定个人信息留存期限与访问授权。拒绝、失败和无变化操作均不写成功审计。安全失败另记脱敏日志。首版不自动清理审计，正式上线前确定留存策略。

## 3. 权限、凭据与查询投影

| 操作 | 最小读取或变更范围 | 规则 |
| --- | --- | --- |
| 内部认证 | 按 login 读取 id、password_hash、enabled、session_version | 仅 Auth 可调用，成功只返回 sub 与 sessionVersion。未知账号走等成本模拟验证，统一失败提示 |
| 内部会话检查 | 按 id 查询 enabled、session_version | 比对原版本，禁止把旧会话升级到新版本 |
| GET /api/admin/me | 账号状态与版本校验后返回 id、login、displayName、role、permissions | 两角色有 self:read。权限点按当前角色推导 |
| GET /api/admin/staff | 只查 [Staff 的八个公开字段](api/admin.md)，不查密码及会话版本 | 两角色有 staff:read，含停用账号 |
| POST /api/admin/staff | 创建账号和 CREATE 审计 | 仅 ADMIN 有 staff:create |
| PUT profile、role、status | 每个入口只修改一个业务字段和相应版本、时间、审计 | ADMIN 分别需要 staff:edit、staff:role、staff:status，禁止自降级、自停用 |

角色与权限点在 User 中固定映射，未知角色拒绝授权并告警。无动态角色表、关联表及跨端角色继承。所有受保护业务先完成令牌校验和内省，再查 User 主库。禁用权限结果缓存。管理端人员查询禁止整行映射后再删敏感字段。

密码限 15–128 字符，拒绝弱口令，不截断、不去空格。建议通过 Spring PasswordEncoder 采用 Argon2id，每条独立随机盐。以 [OWASP 参数建议](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html#argon2id)中 19 MiB、2 次迭代、并行度 1 为起点，测量峰值并发下的内存和延迟后确定参数。验证编码结果含算法前缀且完整存入 255 字符，超长直接失败。密码和哈希不进入日志、审计、响应或 SQL 参数追踪。昂贵计算在行锁外执行。首次读取凭据后结束该次读事务，再校验密码。校验通过后以独立主库查询按同一 id 复查 enabled 和最初的 session_version，不沿用旧事务、缓存或只读副本。账号消失、停用或版本已变化均拒绝认证，禁止用新版本替换旧版本后放行。换码前再执行内部会话检查。

## 4. 事务与并发

1. **预检**　先确认调用者具有操作权限，再查询目标。外部调用、参数校验和新密码哈希在事务外完成。数据库事务内不访问 Auth、Redis 或消息队列。
2. **加锁**　User 在同一连接和本地事务中，将操作者与目标 ID 去重并按数值升序逐个主键执行锁定读。创建只锁操作者。禁止依赖批量查询结果的排序推断加锁顺序。以[锁定读的最新值](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html)重新验证操作者，避免复用旧快照或 Mapper 缓存。
3. **裁决**　操作者缺失、停用或会话版本过期返回 401，权限不足返回 403，再处理目标不存在 404、自锁 409 SELF_LOCKOUT 和版本不符 409 STALE_VERSION。版本匹配且值相同直接返回当前值，时间、版本和审计均不变。
4. **落库**　更新按主键和旧 row_version 同时匹配，实际变更必须影响一行，版本仅递增一次。零行时回滚并核实冲突，禁止盲目覆盖。创建由唯一键仲裁，仅登录名键冲突映射为 409 LOGIN_EXISTS。审计必须在同一事务成功追加，提交成功后才返回事务中的人员结果。
5. **异常**　审计失败整体回滚并返回 500。死锁或锁等待超时显式回滚整个事务，按暂时不可用返回 503，禁止自动重放。MySQL 默认锁等待超时可能仅回滚当前语句，见 [InnoDB 错误处理](https://dev.mysql.com/doc/refman/8.4/en/innodb-error-handling.html)。提交时连接中断可能结果未知，按登录名或目标重新查状态并用 TraceId 核对审计，不把断线视为已回滚。

**并发演练**　A、B 都是管理员。A 先锁定两行并停用 B，B 等待后取得锁，发现自己已停用，返回 401。若 A 仅降级 B，B 的写入返回 403。保留至少一名可用管理员的条件是引导成功、禁止自锁、无删除入口、所有写入都遵守同一锁序。Auth 注销对已通过内省的在途操作保留[总体设计第 6 节](FluxCore-认证中心与用户权限体系总体设计方案.md)的边界。

## 5. 查询与索引

首轮建议用 1,000 名虚构员工及 10,000 条关联审计记录验证。下表均为预期。每个二级索引都增加存储和写入维护成本。

| 场景 | 查询与排序 | 索引及理由 | 写入成本与 EXPLAIN 预期 |
| --- | --- | --- | --- |
| AC-001、003、008 身份和锁定读 | id 等值 | PRIMARY(id) | 聚簇主键，单行定位 |
| AC-005 登录与精确查询 | login 等值，入参先规范化 | uk_staff_login(login) 唯一 | 创建时维护，期望唯一键定位，避免对索引列应用函数 |
| AC-005 列表 | id 降序，page 从 1 起，size 1–50 | 反向扫描 PRIMARY | 无额外排序索引，核查深分页扫描行数。总数单独测量 |
| AC-007、009、013 目标历史 | target_id 等值，按 created_at、id 倒序 | idx_audit_target_time(target_id, created_at, id) | 每条审计追加，预期按目标范围有序读取 |
| AC-009、013 操作者历史 | actor_id 等值，同上排序 | idx_audit_actor_time(actor_id, created_at, id) | 每条审计追加，同时覆盖操作者外键前缀 |
| AC-012、013 请求核对 | trace_id 等值后核对目标与时间 | idx_audit_trace(trace_id) 非唯一 | 每条审计追加，预期索引等值查找 |

列表请求完成内省后，开启短只读事务，以当前操作者状态和权限查询建立本次可重复读快照，再按相同过滤条件查询列表与计数。禁止跨请求复用快照。空页返回真实总数，分页偏移量用检查溢出的整数运算。跨页请求不承诺同一快照。首版不按角色、启停单列建索引。实测分别记录实际 key、访问类型、估算与实际行数、排序和耗时，禁止把索引存在视为已命中。

## 6. 脚本、引导与回退

1. **迁移前**　仅限已授权的隔离环境。核对实例和库名、同名对象、数据、迁移历史与备份恢复能力。遇到已有对象或未识别版本先停下比对，不覆盖、不自动补默认管理员。新库无存量回填。若发现已有 v2 数据，另行设计显示名回填及历史审计映射。
2. **迁移**　后续拟在 `fluxcore-user/src/main/resources/db/migration/` 放置 V1 结构脚本，工具待定。独立迁移身份先建账号表再建审计表，复核约束与索引，记录版本和校验和。避开并发访问与元数据锁。DDL 分步检查，部分完成时停止发布并比对实际结构。运行身份仅有账号所需查询、插入及指定列更新权和审计插入权，无 DDL 或删除权。账号可更新列仅为 display_name、role_code、enabled、row_version、session_version 和 updated_at。使用实际运行身份验证锁定读与插入后获取主键，禁止为测试方便授予全库权限。
3. **一次性引导**　关闭正常写入口，使用独立短连接，显式开启引导。建议在单实例 MySQL 上用命名锁 `fluxcore_user.bootstrap` 串行化引导者。获取失败或超时直接退出。获锁后开启事务，重新确认账号表和审计表均为空，使用私有配置提供的登录名、显示名和初始密码创建 ADMIN 与 BOOTSTRAP 审计。失败一起回滚。提交或回滚后在同一连接显式释放并关闭物理连接，禁止将持锁连接归还连接池。命名锁只约束协作连接，不能替代关闭其他写入口。参见 [MySQL 命名锁](https://dev.mysql.com/doc/refman/8.4/en/locking-functions.html)。
4. **交付**　核验恰有一个启用管理员和一条系统审计，关闭引导、移除私有初始配置再开放服务。已有账号一律拒绝重复引导。管理员意外不可用时走单独授权的恢复流程。真实人员接入前另行完成初始密码安全分发和首次改密。
5. **回退**　关闭写入口，撤销测试授权，恢复兼容的上一应用版本。保留库表和成功审计，不自动降级结构或删库。无 Redis 权限缓存与 ES 投影需要重建。若恢复旧备份，须停写并使恢复前全部授权及会话失效，防止回退版本重新接受旧令牌。

## 7. 验证证据与实施门槛

**静态核对范围**　总体设计中的 10 个账号字段、8 个审计字段、6 个动作，Admin 的 6 个业务操作以及两种角色。以下全部是待执行验收，尚无真实数据库或浏览器测试结果。

| 关联场景 | 输入或故障 | 必须保留的脱敏证据 |
| --- | --- | --- |
| AC-001、005 | 两个管理员并发创建大小写不同的同名账号 | 一次 201、一次 409，仅一行账号和一条 CREATE。密码哈希不出现在响应中 |
| AC-003、006、011、012 | 只读写入、错误端、错误内部身份、内省不可用 | 拒绝状态与表行数、版本不变，无成功审计 |
| AC-007、008 | 对新建 B 提升、降级、停用、启用 | (rowVersion, sessionVersion) 从 (0,0) 依次变成 (1,0)、(2,0)、(3,1)、(4,1)，旧令牌停用后始终 401 |
| AC-009、013 | 互停、同版本双写、相同值重交、审计拒绝插入 | 至少一名可用管理员，过期版本 409，无变化不记审计，失败无半次变更 |
| AC-010 | 两个引导进程竞争、重复启动、切换应用版本 | 一名初始管理员及一条 BOOTSTRAP，无密码重置，原人员记录仍可读 |
| AC-005、009、013 | 代表性数据下核对六类查询 | 执行计划、索引清单、时间精度和 UTC 往返结果 |

确认时重点审阅两项取舍。显示名修改仅记录变更事实，放弃旧值还原。引导依赖单实例命名锁及写入口关闭，未来多主部署需重新设计互斥。确认前保留 OpenSpec v2，暂不生成 SQL、迁移文件或业务代码。

## 8. 数据库专项评审

**结论**　两表模型可以覆盖首版双角色需求。以下设计修订已写入草案，约束能否在目标实例创建、并发行为和执行计划均待实测。先完成整体设计确认，再进入实施。

| 编号 | 风险与修订 | 必须验证的反例 |
| --- | --- | --- |
| DB-01 · 高 | [可重复读的一致性快照](https://dev.mysql.com/doc/refman/8.4/en/innodb-consistent-read.html)可能让密码验证后的复查读到旧账号。第 3 节要求新读事务 | AC-008 在读取哈希后暂停认证，另一连接停用再启用并提交，再恢复认证。即使 enabled 又为真，旧版本也必须被拒绝，新登录可成功 |
| DB-02 · 高 | 审计的可空外键、JSON null 与 SQL NULL 容易混淆。第 2 节区分数据库和服务端约束 | AC-009 在隔离库验证建表结果和约束启用状态。普通动作空操作者、引导带操作者、引用不存在的员工、更新缺前值、JSON null 和数组均应被数据库拒绝。缺键或带密码的对象应在服务层拒绝 |
| DB-03 · 中 | 原 OpenAPI 未限制版本上界。统一使用安全整数，ID 按十进制字符串传递 | AC-013 超出版本上限或有符号 BIGINT 正数范围的路径 ID 返回 400，无变更。最大合法版本仍能读取，实际递增时阻止写入并告警，返回 500 |
| DB-04 · 中 | 仅按 TraceId 或时间核对会把多次写入混在一起。按目标及版本核对审计链 | AC-005、009、013 同一 TraceId 修改两名员工，同毫秒连续修改一名员工。按下方规则分别核对，不得遗漏或重复归并 |
| DB-05 · 中 | 将来多个角色组合会影响最后一名管理员保护，新增角色还会影响已有客户端枚举 | AC-006、007 现阶段拒绝未登记角色。未来切换前逐人比较权限，覆盖停用、撤权及最后一名管理员保护。出现差异即停止切换 |

### 审计完整性核对

在同一个只读快照中按 target_id 分组，解析每条 after_state.rowVersion。首条必须是 BOOTSTRAP 或 CREATE 且版本为 0。只有首个管理员使用 BOOTSTRAP。后续每条前版本等于上一条后版本，后版本恰好加 1。版本不得重复或缺失，记录数应等于账号 row_version 加 1。按动作回放角色和启停变化，检查前值与上一步相符，最终角色、状态、行版本与账号一致。首版仅停用提升会话版本，因此 DISABLE 的有效次数应等于 session_version。若将来新增改密或批量注销，须同步修订此规则。

非连续自增 ID 不能证明审计丢失。发生差异时保存脱敏核验结果、暂停受影响写入并排查，禁止自动补造成功审计。上述核对能识别缺项和版本错位，不能证明历史姓名或抵御具备数据库管理权限的人同时改写两表。

### 角色扩展边界

首版不增加角色关联表。需要第三种角色或多角色时，先评审 Admin 枚举兼容、权限叠加规则和数据范围，再按[总体设计第 4 节](FluxCore-认证中心与用户权限体系总体设计方案.md)迁移。回填时保持 role_code 为唯一授权来源，冻结角色写入后对照新旧权限全集。差异清零、撤权与回退演练通过后才能切换。多角色生效后无法无损写回单枚举，启用前必须确定恢复方案。
