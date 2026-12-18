# 人员查询 503 排查记录 · 2026-12-18

环境为 b55366c、本机 IDEA staff-local 三服务、JDK 25、14 个逻辑 CPU。使用本机隔离员工账号，未重启服务。以下只保存脱敏统计。

## 原始故障

[上轮 R2](../archive/2026-12-18-secure-web-access/review-v2.md) 中，失败的是降级和拒绝写入之后的第一条 GET。按原脚本先后顺序匹配 IDEA 日志，追踪号为 `m6_85ee41c0b2_dcbe231b57`。Gateway 在 14:53:12.802 收到请求，User 在 .811，Auth 在 .825 收到内省 POST。网关在 14:53:13.842 收到清理用的下一条查询。两条请求的入口间隔为 1040 毫秒，不等同于失败请求耗时。日志未包含退出状态、异常分类和数据库耗时，无法对该次失败作唯一归因。

复测时锁定新员工行，在 performance_schema 中看到降级与改名两条事务等待后释放。依次观察降级 200、排队改名 403、读取 200，版本为 1 且显示名未变。测试账号随后停用。

## 隔离实验

以同一有效令牌分别请求 Gateway 和 User 的 GET /api/admin/staff?size=1，再直连 Auth 做等量有效内省。三组依次执行，组内线程用屏障同时放行，客户端超时 8 秒，未重试。直接内省使用本机服务身份，未修改服务端安全配置。各并发度为一次短批次，不能推导长期容量。

| JFR 第二轮 | Gateway → User | 直连 User | 直连 Auth |
| --- | --- | --- | --- |
| 预热单请求 | 409 ms | 408 ms | 395 ms |
| 32 并发中位耗时 | 1024 ms | 1019.5 ms | 1020 ms |
| 32 并发错误数 | 28 次 503 | 29 次 503 | 0，全部 active |
| 恢复单请求 | 408 ms | 407 ms | 393 ms |

首次未采样的 16 并发经网关曾出现 503。第一轮 JFR 中 16 和 24 并发均通过。并发数与失败没有固定分界。

使用 jcmd JFR.start 在 Auth 采集 ExecutionSample，在 User 采集 JavaExceptionThrow。仅统计调用栈含 AdminAuthentication.introspect 的 HttpTimeoutException，排除 HTTP 客户端内部重复抛出。按响应追踪号找 User 入口线程，匹配该线程随后 1.5 秒内的异常。全部 57 次失败均在入口后 1000.8–1004.4 毫秒命中超时，Auth 同时存在对应的 57 条入口记录。28 个经网关失败的请求，从 Gateway 入口到 User 入口为 2–10 毫秒，中位数 7 毫秒。57 个失败请求从 User 到 Auth 入口为 1–110 毫秒，中位数 16 毫秒。这些是同机日志的时间差，包含调度与本地处理。Auth 的 355 个执行采样中 346 个含 BCrypt，第一轮为 557/569。采样占比不等同于请求耗时占比。

[User](../../../fluxcore-user/src/main/java/io/fluxcore/user/api/admin/AdminAuthentication.java) 在内省后才查询员工身份。实测失败发生在读库之前。[Auth](../../../fluxcore-auth/src/main/java/io/fluxcore/auth/staff/AuthSecurity.java) 每次校验机器客户端凭据使用成本因子 12 的 BCrypt。并发下这一 CPU 热点与 1 秒内省期限共同构成可复现的故障路径。未证明原始单次故障也受同样负载影响。未改动期限、哈希强度或授权策略。临时采样已停止，原始记录不入库。
