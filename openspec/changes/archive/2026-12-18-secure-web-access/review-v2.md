# M7 复审与归档结论 · 2026-12-18

对照[首轮逐项评审](review.md)和[设计记录](design-confirmation.md)，AC-001 至 AC-014 在本机员工联调范围内通过。R1 已修订并复测。R2 属于未复现的可用性异常，保留调查项，不将其计作稳定性验证通过。未开展生产验收。

## 复审记录

**R1 · AC-011**　更新当前规格，未改 baseline/v1。实查 Gateway、User 只监听 127.0.0.1，Auth 只监听 ::1。登录会话对 Auth 携带 Cookie，对四个 IPv4 端口不携带。两个内部接口经网关返回 404，直接用员工令牌访问 User 返回 401。六个后台操作分别经网关和直连无令牌请求，12 次均为 401。结合 M5 浏览器证据通过。

**R2 · AC-007**　仅对新建的测试员工加主键行锁，让 A 降级 B，再让 B 修改自己的显示名。通过 MySQL performance_schema.data_lock_waits 观察两条等待事务后释放锁。两轮均为降级 200，等待中的编辑 403。首轮随后查询遇到 503，未确定原因。新建独立样本复测，读取 200，角色只读、行版本 1、显示名未变。两轮样本均已停用。再次对首轮样本执行 10 次查询，均为 200，版本 2，包含降级和停用，显示名未变。未调整阈值或重放写入。后续若再现，保留追踪号，关联 Auth 内省时间、User 连接池等待与请求耗时。

## 本轮实测

| 项目 | 方法与结果 |
| --- | --- |
| 后端 | JDK 25.0.2，设置本机 Auth、User 私有配置路径，执行 `FLUXCORE_STAFF_WRITE_TEST=true mvn -o verify`。12 个模块成功，Common 4、Gateway 11、Auth 17、User 13，共 45 项通过，零跳过 |
| 双端 | Node 24.22.3 与 pnpm 11.25.0。隔离目录首次离线安装缺包，改用原 pnpm 缓存执行 `pnpm install --frozen-lockfile --prefer-offline`，锁文件逐字节一致。两个工程分别执行 `pnpm lint`、`pnpm format:check`、`pnpm typecheck`、`pnpm test:unit`、`pnpm build`。Admin 38、Mall 16 项通过。Chrome 独立加载两个 dist 均显示预览且未发业务请求 |
| AC-010 默认启动 | `python3 scripts/check-services.py` 在临时端口验证八个 JAR 全部 200 UP，端口冲突被拒。重复单启检查默认 Gateway、User 人员入口与 Auth 授权入口均 404 |
| AC-010 并发引导 | 用现有镜像启动临时 MySQL，回环随机端口，空库执行同一 V1。两条独立连接经屏障同时调用 StaffBootstrap.initialize，一次创建，一次拒绝，最终一名员工、一条 BOOTSTRAP，命名锁已释放。临时实例已退出 |
| AC-010 重启 | IDEA 重启 User 前后全量比对当时 12 条人员记录，角色、状态、版本等一致，初始管理员仅一名。Auth 重启后旧令牌 401，新登录后列表一致 |
| AC-012 依赖中断 | User 停止时 Auth 登录 503，无授权跳转。Auth 停止时人员列表 503。通过 IDEA 恢复。随后对 Auth 的 ProtocolGuard.doFilterInternal 第 75 行设置单线程临时断点，命中内省请求。人员创建在内省超时后返回 503 DEPENDENCY_UNAVAILABLE。恢复线程后按唯一登录名查询为零条。该文件断点数恢复为 0，三个联调服务均 UP |

M7 进程控制、并发和浏览器实验使用本机临时脚本，仓库保留命令、观测步骤和结论。所有写测试仅用隔离账号。M7 不改变业务逻辑。回退联调时先关闭网关入口，停止联调配置，再按默认模式检查健康，保留人员与审计数据。HTTP 仅供本机，部署前须另行设计传输安全、持久会话、初始密码交付与容量验证。Mall 真实账号、交易及跨端令牌签发不在本次范围。
