# 营销发放只读对账 v1 实施评审 · 2026-12-25

按[确认记录](design-confirmation.md)完成开发验证。2026-12-25 已通过 IDEA 切换日常 Marketing 并启用对账。首轮扫描 SENT 7 条，其中 GRANTED 3 条、SKIP 4 条，DEAD 和 PENDING 均为 0。用户确认验收完成。无新增表、消息、外部接口、自动补偿或业务写操作。

## AC-R21、R22 · 两类 DEAD

隔离 MySQL 8.4、Redis 7.4 和 RocketMQ 5.3.2。每种故障都在隔离库缩短重试等待，保留实际发送和次数上限。恢复后检查同一营销实例的首轮告警和数据库快照。

|故障|发送|领取 / Inbox / 权益|报告|
|---|---|---|---|
|暂停 Broker 至发送耗尽，再恢复|DEAD 6 次|GRANTED / 1 / 1|GRANTED|
|在隔离实例使用无发放权限的测试身份，再恢复正常身份|DEAD 6 次|QUEUED / 0 / 0|UNRESOLVED|

拒绝发送前后两个队列最大偏移均保持 635。恢复正常身份后两个分类在同一轮各计 1。未重放 DEAD。另一个正常重试样本在第 4 次发送后为 SENT、唯一权益。只读样例对比前后，1258 条发件记录、1259 次发送尝试、1258 条权益、1258 条消费、累计发放 1258 均不变。

## AC-R23 · 约束和复核

- GrantOutbox 映射真实表与输入型主键，GrantAuditMapper 继承 BaseMapper。自定义查询仅在同名 XML，调度器只用两个 SELECT。EXPLAIN 显示 ix_due 范围扫描，物化结果上限 50，领取、活动、两路消费和两路权益均 eq_ref，冲突使用 source_id。无全量扫描领取表。
- 隔离事务回滚样例覆盖同一时间 101 条记录分页 50/50/1、未决、缺失证据、券过期、已用权益及归属错配。单测注入 QueryTimeoutException，失败页不推进，其他状态继续，完成后重取上界。验证 10 条样本上限、分类改变与 5 分钟抑制。未人为锁死数据库。
- 在原服务旁增加两个启用对账的实例，均启动并跨周期推进，没有消费者 ID 冲突或 CHECK_FAILED。预览前后各 20 次均 200，P95 48.9 → 55.8 ms，采样 pending、timeout 均为零。实例数量也改变，不能据此认定差值由对账导致。短时观察不代表完整历史遍历耗时。BUG-007/011/012 分别覆盖预览、短场恢复、同机消费者。
- JDK 25，默认沙箱下 Mockito 无法自附加。使用隔离依赖和允许本机进程的环境重跑。设置 FLUXCORE_MARKETING_SETTINGS 指向隔离配置，并将 FLUXCORE_GRANT_AUDIT_TEST、FLUXCORE_MARKETING_TEST、FLUXCORE_MARKETING_MQ_TEST 设为 isolated，执行 mvn -o -pl fluxcore-marketing -am verify，Marketing 13、Common 4、消息组件 1，全部通过，无跳过。仅在隔离测试库和专用 Broker 执行。根目录 java scripts/CheckJavaBraces.java、mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt、java scripts/CheckJavaOverrides.java 通过，167 份 Java 文件均零遗漏。

## 运行边界

[启停与人工核对](../../../../doc/local-infrastructure.md#营销发放对账与商城首查)。游标按进程保存，重启可能重复报告。每状态 30 秒最多 50 条，SENT 大历史的发现延迟可明显超过 120 秒。没有 Outbox 的领取需要人工反查。关闭开关重启 Marketing 即可回退。
