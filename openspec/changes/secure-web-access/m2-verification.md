# M2 · 本地人员库验证记录

2026-12-18，分支 0.0.1-SNAPSHOT。[确认记录](design-confirmation.md)与 baseline/v1 中四份快照已逐一比对。

## 数据结构与权限

- 本机 Docker Compose 的 mysql 服务健康，MySQL 8.4.13，utf8mb4_0900_ai_ci、UTC、严格模式。首次核验仅有系统库和 nacos_config。新库 fluxcore_user 独立创建。第一次迁移授权语句中下划线转义错误，确认尚无表后修正库名引用再继续，未重建库。
- [V1 结构](../../../fluxcore-user/src/main/resources/db/migration/V1__staff.sql) SHA-256 为 `d646e5028a2c9fc033f1c0c75382ef02dae140147d81039dd586a1cd1316097d`。使用独立迁移身份一次执行。staff_account 10 列、1 唯一键、6 个 CHECK，staff_audit 8 列、2 个外键、5 个 CHECK，各有独立主键。迁移账号和引导账号均已锁定。
- 应用账号只允许账号表查询、新增及更新 display_name、role_code、enabled、row_version、session_version、updated_at，审计只准 INSERT。MySQL 端要求 SSL，开发连接仅使用本地 127.0.0.1:3306。当前 JDBC REQUIRED 提供加密，不验证 MySQL 主机身份，仅限隔离本机。
- [引导工具](../../../fluxcore-user/src/main/java/io/fluxcore/user/staff/StaffBootstrap.java)独立于服务启动。引导时暂停写入，使用单独身份，仅需两表 SELECT(id) 和 INSERT。传入 `--initialize-local` 与私有数据库配置文件路径，随机口令通过标准输入提供。不可用运行账号替代。已生成一名 local_admin 和一条 BOOTSTRAP，哈希类型为 Argon2id，重复引导被拒绝。未进行两个引导进程同时启动的演练。

## 运行与测试

默认不启用 staff-local，原健康检查可用，不需要数据库。联调配置仅绑定回环，须提供 FLUXCORE_USER_SETTINGS 指向私有 properties 文件，包含 spring.datasource.username、spring.datasource.password、fluxcore.auth.service-hash。服务身份 fluxcore-auth 使用独立 BCrypt 12 哈希。实际启动另需 FLUXCORE_USER_KEYSTORE 指定 PKCS12 资源和 FLUXCORE_USER_KEYSTORE_PASSWORD。禁止提交这些文件或将凭据放入命令参数。关闭联调配置即可回退应用，保留数据和审计。

本机从仓库根目录运行，先确保 Maven 使用 JDK 25。默认 Maven 的 JAVA_HOME 未满足 Enforcer，显式使用 25.0.2 后通过。首次依赖下载需 Maven 缓存写权限。

```sh
export JAVA_HOME=/Users/w/Library/Java/JavaVirtualMachines/openjdk-25.0.2/Contents/Home
export FLUXCORE_USER_KEYSTORE="file:$PWD/.fluxcore/tls/user.p12"
export FLUXCORE_USER_KEYSTORE_PASSWORD="$(cat .fluxcore/tls/store.password)"
FLUXCORE_USER_SETTINGS="$PWD/.fluxcore/user-private.properties" mvn -pl fluxcore-user -am test
```

- Common 4 项，User 6 项，零失败、零跳过。未设置 FLUXCORE_USER_SETTINGS 时 LocalStaffTest 不执行。测试读取同目录的本机测试管理员与服务凭据，仅限隔离测试环境。
- AC-001、003、011 的局部证据为 MockMvc 模拟 HTTPS 请求、实际 MySQL 和服务身份校验。验证正确登录、会话状态、缺失身份、非法 Basic、Bearer、浏览器 Origin 拒绝。另见下方真实 HTTPS 测试，未验证 Auth 或 Gateway。
- AC-005、009、013 的局部证据为受限身份行锁读取、临时写入测试事务及回滚。重复登录名、版本溢出、非法角色、非法操作者、外键缺失、前值缺失、JSON null 和数组均拒绝。审计读取被拒。事务回滚可能留下正常的自增间隙。
- AC-008 用模拟 Mapper 验证密码校验后原会话版本失效即拒绝。真实并发停用再启用仍需验证。AC-010 默认骨架通过 Spring 测试上下文及健康接口检查。
- [执行计划脚本](../../../fluxcore-user/src/test/resources/db/staff_plans.sql)由核验身份在单独连接中运行，使用临时表 1,000 名员工与 10,000 条审计。主键和登录名均单行定位。列表偏移 800 返回 20，PRIMARY 倒序扫描 820 行。按目标、操作者、TraceId 分别使用 idx_audit_target_time、idx_audit_actor_time、idx_audit_trace。合成版本链条数及去重计数异常为 0。正式写入链、并发回滚和多设备场景待 M6–M7 验证。

## 本机 HTTPS 专项验证

用户另行授权两条 hosts 映射和专用开发证书信任。auth.fluxcore.test、user.fluxcore.test 均解析到 127.0.0.1。两张独立 CA:FALSE 证书在 macOS 当前用户钥匙串限制对应 SSL 主机，截止 2027-06-16 UTC。系统验证成功，本地自签证书没有公共 CT 记录。项目使用私有 PKCS12 信任库，未更改全局 JDK。撤销时只移除本次两个域名的映射及对应证书信任，先按指纹核对，保留其他条目。

UserTlsTest 以独立 HTTPS 随机端口启动测试上下文。首次握手中断，限定两个域名必须解析为本机并直连后通过。匿名 401，服务身份 200 且拒绝消费者主体，错误主机名握手失败。未配置证书时该测试跳过。实际主库在测试回滚后仍各一行，审计链错误 0。后续 M6 复验真实并发、角色及状态回放。
