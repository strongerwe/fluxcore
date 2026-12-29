# P1 消费恢复与 P2 日常运维中心联合设计 v1（待确认）

## 需求与现状

[提案](proposal.md)将已验收的隔离能力分阶段接入本机。12 月 28 日只读核查时，Gateway 18080、User 18082、Marketing 18087 健康均为 UP。Admin 5174 可加载模块但入口开关关闭，6174 已开启。日常 local_admin 为在职 ADMIN，员工 ID 为 1。营销库缺 V3，发件只有 4 条 SENT。服务健康不能证明消费分配，也无法据此确认发放结果。

本版只调整日常运行配置、已有迁移的应用范围和运维说明。不改变默认开关、代码、依赖版本、服务边界、消息协议及隔离环境。保留原登录、秒杀、订单、搜索和对账配置。

## 验收场景

| AC | 操作与前置条件 | 预期结果 | 验证方法 |
| --- | --- | --- | --- |
| 1501 | 日常 Marketing 单进程切换 | 两组就绪后 60 秒内有分配 | 对比前后 JVM 属性、成员、实际队列与 5 分钟位点，BUG-012、013 |
| 1502 | 未达条件或风险出现 | 停止 P2 并恢复原配置 | 对照隔离回退记录，日常失败时复查两组 |
| 1503 | 检查目标、备份与 V3 | 缺表仅建一次，漂移停止 | 比对结构、授权与账号，BUG-009 |
| 1504 | 只读开放 | 仅名单内可读，均不可恢复 | /me、接口及审计前后核对，拒绝写入在隔离验证 |
| 1505 | 双名单与写开关 | 仅目标员工获权，重复不新增周期 | 日常读权限快照，隔离重放、过期和锁竞争，BUG-007 |
| 1506 | 撤权或结果未知 | 保留原回执和投递进度 | 隔离验证撤权及超时核对，BUG-011 |
| 1507 | 5174 工作台与导航进入 | 手机、桌面均可进，返回保留筛选 | 浏览器录制来源、路径、状态，BUG-004、010 |
| 1508 | 隔离确认、超时、离页 | 旧详情清除，禁止自动重交 | 检查焦点、请求数与迟到响应，BUG-002、014 |

## 方案与取舍

### P1 只调整 Marketing JVM

[RocketMQ 5.3.2 隔离实验](../../../doc/experiments/2026-12-28/grant-restart.md)中，17 秒暂停后默认组完全恢复耗时 137.50 秒，候选组三轮为 17.40、17.18、17.12 秒。断流 69.15 秒后双通道在恢复网络后 26.81 秒内通过。详见[隔离复评](../archive/2026-12-28-bound-grant-consumer-recovery/review.md)。这些数字只说明隔离结果。

在 IDEA 的 FluxCore Marketing JAR 的 VM options 加入唯一一项 `-Dcom.rocketmq.remoting.client.closeSocketIfTimeout=false`，位于 -jar 前。保留 marketing-local 和原私有配置路径。已有冲突先停查。该参数影响进程内生产者与消费者，半开连接可能持续更久，因此同时观察发送超时及两组消费。全局 JAVA_TOOL_OPTIONS 会影响其他服务，等待旧成员离线耗时不稳定，均不选用。

### P2 按依赖分批启用

以下服务属性前缀均为 `fluxcore.marketing.messages.`，通过私有配置设置，保留原 profiles。配置名单前重新核实登录名、ID、在职与角色，发现变化先暂停。

| 位置 | 第一阶段只读 | 只读通过后 |
| --- | --- | --- |
| Marketing 18087 | enabled=true，requeue=false | 确认 fluxcore.marketing.writes 允许后 requeue=true，保留 P1 参数 |
| User 18082 | enabled=true，readers=1，operators 为空，requeue=false | operators=1，requeue=true，保留 readers |
| Gateway 18080 | enabled=true，保持实时授权 | 继续按权限校验，无独立恢复开关 |
| Admin 5174 | 私有 .env.development.local 设 VITE_STAFF_LOCAL=true 和 VITE_GRANT_MESSAGES=true | 重新读取员工权限，保持其他 Vite 开关 |

先启动 Marketing、User，后启 Gateway、Admin。只读通过后先准备数据库 INSERT 和 Marketing，再由 User 最后授予操作权。每次重启复核依赖与两组分配。若总开关关闭、名单有其他员工或环境混用，保留现场暂停，不强制覆盖。一次性开放读写会让迁移故障与权限故障难以区分。

## 接口、事件与故障处理

- 复用 [Admin 契约](../../../doc/api/marketing-messages-admin.openapi.yaml) 和[授权规格](../../specs/admin-access/spec.md)。GET /api/admin/me 提供 marketing-message:read 和 marketing-message:requeue。Gateway 与 Marketing 执行实时校验，写入在锁内复核，授权超时拒绝。无 Mall、内部或新 API。
- fc_marketing_grant_v1_c 消费 fc_marketing_grant_v1。fc_marketing_order_v1 消费 fc_order_benefit_cmd_v1，检查结果主题 fc_benefit_order_result_v1 和订单侧回执。对照 Outbox、Inbox、领取、权益和冲突，按原事件幂等，重复或迟到消息不得覆盖终态。
- 仅原发放事件 DEAD、排队满 120 秒、领取仍 QUEUED、无租约、无消费或权益、无冲突且从未受理，方可在排障后申请。按现有规则再次核验证据与版本，受理后原发件恢复 PENDING，最多再尝试 6 次。再次耗尽、消费死信或冲突转人工核查，不新建事件。
- 202 只表示受理。清除旧快照，立即查详情，必要时再间隔 2、5 秒，总计最多 3 次。终态、失败或离页停止自动检查。提交结果不明只按原请求号间隔 1、2、7 秒查本人回执，不自动重发。撤权后清理敏感内容。见[既有处置评审](../archive/2026-12-28-design-marketing-message-intervention/review.md)与[反馈回归](../archive/2026-12-28-refresh-grant-message-after-decision/review.md)。

## 联合评审范围

[消费增量](specs/rocketmq-client-identity/spec.md)、[处置增量](specs/marketing-message-intervention/spec.md)、[前端增量](specs/web-applications/spec.md)与[页面示意及接口映射](frontend-design.md)同版评审。5174 工作台 → 运维中心 → 异常消息 → 发件详情，按权限显示证据或恢复确认。Mall 仅回归买家权益，Auth 保留员工登录回调。隔离 6174 独立验证写入。

## 数据库影响

按[数据库设计](database-design.md)核验 MySQL 8.4.13、备份、V3 及表级 SELECT、INSERT。即使只读，详情也需要审计历史。V2 属增强对账，本次不启用。

## 发布、验证与回滚

1. 先记录各服务实际版本、配置差异和脱敏基线。使用 IDEA 控制台重启。以 `jcmd <pid> VM.system_properties` 仅筛选目标键，不保存完整输出。按[本机手册](../../../doc/local-infrastructure.md)对两组执行 mqadmin consumerConnection、consumerStatus、consumerProgress。检查实际队列归属，不能只数连接。
2. 就绪后按 0、30、60、120、300 秒采样。60 秒无有效分配、有积压且连续两段无位点推进、出现重复权益或持续发送超时，停止扩大范围。无流量只记录静态可用性，新增业务消费待自然流量核实。禁止日常暂停 Broker 或造数。版本不一致时先隔离复测，避免恢复脚本与 6174 验收栈共享端口。
3. P1 通过后执行 P2 只读，再开放操作权限。日常仅执行 GET、菜单与授权检查。隔离环境复核恢复、拒绝、撤权和超时，区分历史证据与本次结果。记录浏览器、端口、授权差异和数据库前后统计，更新手册中原有限隔离说明，不提交私有配置。
4. P2 故障先在所有日常 Marketing 实例关闭 requeue 并重启，再撤 User 操作名单和开关，排空在途，按数据库设计收回新增权限。必要时隐藏 Admin 入口并关闭 User、Gateway、Marketing 查询。保留处置记录和已受理发件。P1 可独立撤销新增 JVM 参数，以原组重启复核，不清位点。若两项均异常，先停处置。

## 待确认事项

是否批准本机 v1 按 P1 → P2 只读 → 仅 local_admin 获处置权的顺序实施，包含相关服务重启、备份试恢复、V3 建表和最小授权？真实异常消息的恢复提交、日常故障注入、V2 与其他环境均不在授权范围。
