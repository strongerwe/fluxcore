# 2026-12-21 · Mapper 改造验证

## AC-012 实体与通用方法

- 基线 8ac20e80。5 个 Mapper 继承 BaseMapper，使用 StaffAccountEntity、CustomerAccountEntity、ProductSpuEntity、StockEntity。员工两个 Mapper 共用表实体。前三张表主键自增，库存 sku_id 由业务传入。
- 29 处 SQL 注解归零。库存余额和商品摘要使用 selectById，员工计数、按登录名取 ID、会话复核和商城本人资料使用 Lambda 条件。两类账号默认排除密码散列，认证查询单独取值。新增测试覆盖三个账号 Mapper 的默认投影、员工过滤和过期会话、商城资料字段。
- 员工写入改名 insertStaff 和 updateStaff，保留原事务及写入行数校验。未变更 DDL、HTTP 接口、业务 JDBC 或授权范围。

## AC-013 XML 与隔离回归

- 逐份解析 XML，核对 23 条自定义语句的 namespace、方法名和参数绑定。检查无字符串插值，5 份 XML 均随对应 JAR 打包到 BOOT-INF/classes/mapper。
- 临时 MySQL 8.4 使用独立端口、随机身份及内存数据目录，按模块 V1 起顺序初始化。执行 `mvn -o -fae -pl fluxcore-user,fluxcore-product,fluxcore-inventory -am verify`，启用员工写入、商城账号、地址、商品和库存隔离测试。首次临时库账号权限过宽，LocalStaffTest 检出 staff_audit 可读。将临时账号改为表级授权，审计仅 INSERT，原断言保留。重跑 `mvn -o -pl fluxcore-user -am verify` 成功。
- 按模块最终结果，User 19、Product 12、Inventory 14 全部通过，无跳过。覆盖登录、资料投影、撤权及审计回滚、商品分页可见性与并发上下架、库存锁与版本竞争。未连接日常业务库，未重启 IDEA 服务，未做前端联调。
- 根目录执行 Maven test-compile 和 dependency:build-classpath 后运行 CheckJavaOverrides、CheckJavaBraces，148 个文件均零违规。OpenSpec 严格校验 17 项通过，git diff --check 通过。
- 另行执行默认配置 `mvn -o verify`，13 个构建项目成功，97 项中 57 通过、40 跳过、零失败。该轮未启用隔离开关，不能与上述 45 项累加。临时容器和测试凭据已清理，原 MySQL 健康。
- 如需回退，将四个实体、五份 XML 与接口、StaffService 及相关测试一起恢复到改造前状态，重新构建三个服务。无需数据回滚。

## 验收与归档

2026-12-21 用户确认现有 5 个 Mapper 改造验收通过。5 项任务已完成，AC-012、AC-013 已同步至 [project-structure 主规格](../../../specs/project-structure/spec.md)。
