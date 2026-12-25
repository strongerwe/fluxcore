# BUG-011 修复验证 · 2026-12-24

**2026-12-25 用户验收通过，已同步规格并归档**。对应 [v1 基线](design-confirmation.md) 与 [AC-901～906](specs/marketing-claims/spec.md)。日常环境保持停止，开关默认关闭。双实例部署前需处理 [BUG-012](../../../../doc/FluxCore-Bug防复发清单.md#bug-012--同机双实例的-rocketmq-消费者标识重复)。

## 实现与安全依据

[ClaimGate](../../../../fluxcore-marketing/src/main/java/io/fluxcore/marketing/ClaimGate.java) 复用每轮扫描的 Lua 检查，先判原有异常及 30 秒过期，再判短场次。领取路径没有新增往返。5 秒仅是候选条件。用主键 FOR UPDATE NOWAIT 与 [Claims.submit](../../../../fluxcore-marketing/src/main/java/io/fluxcore/marketing/Claims.java) 争用同一行。EXPLAIN 为 const、PRIMARY、1 行。MySQL 3572 跳过本轮。锁内条件更新重新判断时间、阶段、代次、状态和持久余量。切代提交后才在锁外按实际领取人重建，条件发布成功才计入 published。

旧请求若先持锁，复核器无法抢占。若后持锁，原请求会被代次或状态拒绝。旧回调只处理原代次键。发布失败时不猜测事务结果，保持原接管机制。未修改 API、页面、迁移、消息契约和生产 MQ 客户端。

## 断流、锁和恢复

隔离 MySQL 8.4、Redis 7.4、RocketMQ 5.3.2，双 Marketing JVM，经本机 Gateway 与真实 OAuth。隔离副本用提交前连接标记和 TCP 转发器定向断开 A 的 JDBC 连接。原始复现见[专项复盘](../../../../doc/FluxCore-秒杀第一阶段专项技术复盘.md)。时间从发出请求前至首次观测新代次 READY，包含采样延迟。

| 场景 | 观测及判定 |
| --- | --- |
| AC-901 旧版 | 剩 17.09 秒时 A 提交未送达，剩 11.13 秒 B 仍为 503。结束时零领取。长场次剩 48.66 秒的对照可普通重建 |
| AC-901 开启 | 18 秒窗口 5.76 秒恢复，B 主动提交 202。另两次错开相位为 5.72、7.42 秒，B 均 202。三场最终均仅 B 获发。18 秒样本所在实例分钟最大扫描间隔 3.31 秒，提前尝试 16 ms |
| AC-902 | 提交回包丢失时 A 收到 503，反馈已记录。执行中断流时 performance_schema 观察到 COMMIT 未结束且没有回包，反馈先 UNCONFIRMED 后 RECORDED。两者均未重复开放。隔离库提交延时已恢复 0 |
| AC-903 | [EarlyRecoveryTest](../../../../fluxcore-marketing/src/test/java/io/fluxcore/marketing/EarlyRecoveryTest.java) 使用真实活动行锁保持 5.1 秒，竞争者在 2 秒限时内退出。解锁后两个复核器只切一次。旧请求及 FINISH 未改变新代次已扣名额 |
| AC-904 | 验证 31、30、18、4、0 秒与 4.999、5、5.001 秒边界，含混合年龄、优惠券、满额和开关关闭。注入部分键写失败模拟中断，未提前开放，模拟经过 31 秒后关闭提前开关仍可接管 |
| AC-904 实例 | Redis 暂停 4.5 秒，领取返回 503，扫描记录超时。4 秒到期和人工置停场样本随后都为 409，零受理，键仍有 TTL。另一个首次反馈时约剩 5.94 秒的样本虽切代但最终无人领取。恢复不保证发满 |

## 双端与对账

- AC-905 · Chrome 从 Mall 首页进入限时秒杀和活动详情，OAuth 回跳后按 Enter 领取。丢失回包返回 503，A 恢复购买资格，退出切到 B 无购买入口，再切 A 手动核对三次。全程一次 POST。1440 与 375 px 验证，窄屏无横向溢出。
- Admin 工作台进入秒杀活动，经侧栏、顶部中心和 375 px 抽屉键盘进入详情。只读账号进度 200，显示总额 1、已发 1、排队 0、剩余 0。无权限账号无营销入口，直连 403。浏览器回归与短场次切代在不同样本完成，未覆盖所有弹窗焦点及失败提示组合。
- 首批五个断流场次含一个未领取，再加一个浏览器样本。其余五场逐人关联领取、权益、Outbox、Inbox 各 5 条，均已发放，冲突为 0。到期时已受理者可查询，非持有人查不到他人记录。
- **独立风险 BUG-012** · 初跑两个同机进程共用相同 RocketMQ 客户端 ID，两个队列中一个积压 2 条，5 笔中只有 3 笔完成。单改 JVM 的 IP 参数无效。仅在隔离副本给第二实例的客户端名加后缀，消费组不变，积压和在途均归零。此结果依赖实例标识唯一，禁止据此宣称原版同机双实例发放已通过。

## AC-906 成本与回退

同机单实例服务层，每轮 1,000 位买家抢 100 份，独立模拟 IP。四组各预热一次，再交错测三轮。每轮首次 202 和不同获益人各 100，队列排空。表中 SQL 为三轮未准入后复核调用总数，P95 取三轮中位数。压测直接调用服务，不含网关、认证或定时扫描。

| 反馈合并 | 提前恢复 | 待确认 / 3000 | P95 | SQL |
| --- | --- | ---: | ---: | ---: |
| 关 | 关 | 2301 | 355 ms | 5400 |
| 开 | 关 | 0 | 294 ms | 22 |
| 关 | 开 | 2544 | 358 ms | 5400 |
| 开 | 开 | 0 | 293 ms | 23 |

开启反馈合并时两组均满足 AC-801，双开 SQL 降幅 99.57%。提前恢复本身无法消除高并发待确认，关闭反馈合并的两组均不符合该性能阈值。

合成排队记录只用于测量重建，排除在消息对账之外。100、10,000、99,999 条各留一份，双实例从开放候选至观察 READY 分别为 1.69、2.57、2.31 秒，含扫描等待。对应两实例中较长的单次尝试为 12、35、266 ms。配额上限 100,000，满额无提前候选，普通接管 100,000 条从触发到观察 READY 约 436 ms，Redis 持有人含占位符 100,001，余量 0。两实例连接等待采样均为 0，仅代表采样时刻。以上为本机单次样本。

按[运维说明](../../../../doc/local-infrastructure.md#秒杀临近结束时恢复名额)关闭提前开关并重启所有 Marketing 实例，保留反馈合并与普通扫描。不得清键、回退代次或自动补发。

## 检查记录

- 隔离配置启用 FLUXCORE_MARKETING_TEST 和 FLUXCORE_MARKETING_MQ_TEST，FLUXCORE_MARKETING_SETTINGS 指向专用配置。运行 `mvn -o -pl fluxcore-marketing,fluxcore-gateway -am package`，Common 4、Gateway 15、Marketing 10，零失败、零跳过。包含优惠券、旧回调和重复消息回归。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaOverrides.java` 通过，161 份 Java 源码零违规。
- `openspec validate fix-flash-quota-recovery --strict` 和 `git diff --check` 通过。隔离副本的断流、压测、浏览器和实例名改动均未纳入产品代码。临时服务与四个专用容器已停止，未改变日常应用配置。
