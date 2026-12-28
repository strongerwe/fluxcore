# v1 实施评审 · 2026-12-26

**暂缓启用，2.1 保持开放。** [两套对照和复测数据](../../../../doc/experiments/2026-12-26/queue-first.md)中，复测预览 P95 中位数增加 78.8%，C5 仍出现 23 次 CLAIM_UNKNOWN。排队核对本身达到时效目标。未改日常索引或开关，未同步归档。

|场景|检查结论|
|---|---|
|AC-R23、24|默认关闭，原模式按状态扫描。增强模式同一线程，未执行路径保留优先级。索引不可见回退、真实查询超时恢复、失败页重试和三周期轮换已测。软预算依赖 JDBC 与连接池实际等待。|
|AC-R25、26|领取实体以 INPUT 主键映射，ClaimMapper 继承 BaseMapper，XML 限额后关联。既有发件唯一键防止放大结果。共享分类片段首测漏选 reason，已修正并回归。覆盖缺发件、孤立 Inbox、错误权益、阈值边界、同时间分页及较晚新增。|
|AC-R27、28|全局快照单语句，成功空集合年龄为空。超时与过期通过替身测试，双进程样本独立。日志不输出买家、原始异常及载荷。多进程不会共享样本抑制状态。|
|BUG-007、011、012|复测 594 次预览状态和金额正确，尾延迟超标。保留原资格与事务围栏，EarlyRecoveryTest 和 MqClientIdentityTest 通过。双实例实验仅启动两个核对器，未重演整套临近结束故障及双服务 MQ 演练。|

## 验证与回退

- 临时 MySQL 8.4.13、Redis、RocketMQ，设置隔离测试标志 FLUXCORE_MARKETING_TEST、FLUXCORE_MARKETING_MQ_TEST、FLUXCORE_GRANT_AUDIT_TEST 和专用 FLUXCORE_MARKETING_SETTINGS 后执行 `mvn -o -pl fluxcore-marketing -am test`，Marketing 14 项、依赖模块 5 项通过，无跳过。补充页间新增及孤立消费断言后，在独立夹具再跑 GrantReconciliationTest，4 项通过。隔离副本 Maven package 成功。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaOverrides.java` 通过，169 个 Java 文件零遗漏。OpenSpec 全量严格校验 20/20。
- 下一步在固定历史规模下对齐连接等待、占用、锁等待和预览时间线。P95 回到门槛内且无新增超时、超发、重复发放后再评估启用。保留 [操作与回退说明](../../../../doc/local-infrastructure.md#领取优先模式隔离验证)。
- 停止隔离应用并核对容器 ID 后清理五个临时容器。日常六个容器仍运行，十个后端 UP，两个前端 HTTP 200。
