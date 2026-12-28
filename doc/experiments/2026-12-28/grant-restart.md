# BUG-013 · 营销发件在 Broker 暂停和应用切换后延迟消费

**2026-12-28 隔离恢复 v1 验收通过。日常配置未变。** 影响已发送而尚未消费的消息，禁止因此开放 SENT 重投。与 [BUG-012](../../FluxCore-Bug防复发清单.md#bug-012--同机双实例的-rocketmq-消费者标识重复) 区分，本次同机实例的客户端 ID 均不同。

## 触发与对照

在临时 RocketMQ 5.3.2、MySQL 8.4.13、Redis 7.4 和独立端口应用中演练。只对临时 Broker 注入故障。

1. 恢复操作测试暂停过 Broker，两个 Marketing 实例退出后复用同一环境跑 ClaimFlowTest，首次优惠券场次期望 100 份，断言时仅 50 份。库内剩余 50 条 SENT + QUEUED。旧夹具未采集当时的消费组成员，不能确定与下述复现完全同因。
2. 换新隔离环境跑同一测试，优惠券和秒杀各 100/100 发放，重复消费后权益仍唯一。该测试通过只能验证正常链路。
3. 在第二套环境中启动两个 Marketing 实例，写入一组新的 100 条模拟 PENDING。随后暂停 Broker 17 秒，恢复后退出两个应用，启动一个新实例，写入第二组 100 条。用 mqadmin consumerConnection、consumerProgress 和同库 claim、marketing_inbox、benefit 联查。最后切换到另一单实例观察第二组积压，期间没有修改业务记录或手动重投。

|阶段|数据库结果|消费组与队列|
|---|---|---|
|双实例正常|0.87 秒观察到 100 条 Inbox、100 份权益、0 排队|刚完成时进度上报尚有差值，两个队列分别差 8、10，均为在途|
|故障后双实例切单实例|62.76 秒观察窗结束，第二组 0 条 Inbox、0 份权益、100 排队|窗口内仍列出两个已退出客户端及一个新客户端，三个 ID 不同。两队列 Broker 位点各 200、消费位点各 150，各差 50、在途各 1|
|再次启动单实例，重新计时|第 6 至 42 秒采样仍有 50 笔排队，第 46 秒已有 100 条不同 Inbox 和 100 份不同权益，排队归零|第 6、30 秒附近仍有 3 个成员，发放完成后复查仅 1 个成员，两队列消费位点均为 200，积压和在途均为 0|

## 初次复现后的判断（保留原记录）

现象与旧成员保留、队列重新分配延迟一致。仍需分别控制暂停、进程退出次序与客户端心跳，采集 Broker 注销日志和每次分配结果，明确超时窗口和恢复目标。两个观察窗起点不同，第 46 秒是最后一次启动后的采样点。未修改 RocketMQ、客户端重试或心跳参数。

复测需覆盖同机多实例、正常缩容、暂停后立即缩容与等待成员消失后再启动。核对各队列、客户端、业务排队、Inbox 与权益唯一性。仅重启成功或干净环境通过不能关闭问题。

## 追加对照 · 2026-12-28 下午

同版本隔离环境，发放组 fc_marketing_grant_v1_c，两个队列。每批 100 条合成领取经 Outbox 发出。先双实例预热，再按组注入故障。下表时间为北京时间，处理用时从测试数据写入后到探针观测完成，包含查询开销。它与 Broker 恢复到积压消失的总时间分开统计。

|操作|成员与分配|处理结果|
|---|---|---|
|正常双实例停一个|13:31:12 余下实例接管两队列|100/100，1.24 秒|
|正常双退单启|13:34:53 仅新成员|100/100，1.28 秒|
|暂停约 17 秒后立即双退单启|13:32:12 有四条连接，三个不同 ID，唯一活实例未获队列|64.58 秒观察窗内 0/100。恢复 Broker 后约 129 秒首次观测排队清零|
|暂停后等旧成员消失再启动|13:35:43 恢复，13:37:51 仍有四条旧连接。13:38:05 Broker 明确返回 206 组离线，13:38:15 仅新成员|等待至确认离线约 142 秒。启动后投放 100/100，处理 1.26 秒，两队列位点各 350/350|

### 立即替换的证据链

1. 13:31:42 暂停，13:32:00 恢复。两个旧 JVM 均记录注销成功。原连接已移除，同一批旧 ID 还有端口 62414、62428、62434 的心跳注册与连接失活日志。日志精度为秒，无法断言同秒内的执行先后。
2. 13:32:03 旧进程均已停止。新 ID 前缀 b30c84 排在 10da2d 和 6ec0da 之后，后者对应两条连接。两队列均为 Broker 位点 150、消费位点 100、在途 1。13:33:54 仍有 100 笔排队。
3. 13:34:02 Broker 过期扫描移除上述三条发放组连接。13:34:06.914 客户端记录成员数 1、分配数 2。13:34:09 首次观测排队归零，随后两队列均为 150/150，在途归零。同期订单权益组也有过期连接，本轮未验证订单权益业务。

RocketMQ 5.3.2 的[注销处理](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/broker/src/main/java/org/apache/rocketmq/broker/processor/ClientManageProcessor.java)针对当前连接，[消费组成员表](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/broker/src/main/java/org/apache/rocketmq/broker/client/ConsumerGroupInfo.java)按连接维护。注销成功无法证明同一 ID 的所有连接已移除。[客户端排序](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/client/src/main/java/org/apache/rocketmq/client/impl/consumer/RebalanceImpl.java)后按[平均分配策略](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/client/src/main/java/org/apache/rocketmq/client/consumer/rebalance/AllocateMessageQueueAveragely.java)分配，两个队列只分给前两位。该次停顿与[过期扫描](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/broker/src/main/java/org/apache/rocketmq/broker/client/ConsumerManager.java)和[默认 120 秒过期配置](https://github.com/apache/rocketmq/blob/rocketmq-all-5.3.2/common/src/main/java/org/apache/rocketmq/common/BrokerConfig.java)吻合。该值并非端到端恢复上限。

### 候选参数初筛

仅对临时 Marketing JVM 设置 `-Dcom.rocketmq.remoting.client.closeSocketIfTimeout=false`，重复暂停 17 秒后立即替换。两轮均在新实例启动后投放，以下处理时间不含启停。

|轮次|Broker 恢复|首次查询仅新成员|100 笔处理时间|最终两队列各自位点|
|---|---|---|---|---|
|A|13:39:14|13:39:28|1.26 秒|450/450，在途 0|
|B|13:40:18|13:40:30|1.27 秒|550/550，在途 0|

包含预热与对照的 11 批共 1,100 笔最终均为 SENT，每批 100 个不同领取、100 个匹配原事件的不同 Inbox 事件、100 份不同权益、0 排队。默认组立即替换仍按原窗口失败记录。四个临时容器和临时进程已停止，日常十个后端健康检查 UP，两个前端首页 HTTP 200。

两轮样本只能支持继续验证，暂停 Broker 不能覆盖持续断网。按[确认设计](../../../openspec/changes/archive/2026-12-28-bound-grant-consumer-recovery/design.md)补测持续故障、订单权益、回退与多轮分配。未修改日常启动参数。

## v1 正式隔离回归

[脚本、逐组结果与回退证据](../../../openspec/changes/archive/2026-12-28-bound-grant-consumer-recovery/review.md)记录默认组恢复后 61.87 秒仍为 0/100，137.50 秒才完全恢复。候选组从 Broker 恢复开始计时，包含双退单启、发放及位点追平，连续三轮为 17.40、17.18、17.12 秒。持续断流 69.15 秒后恢复，26.81 秒内两个通道均达标。默认回退后复核通过。本轮等待组 11.33 秒即确认离线，与早期样本不同，仍按实际成员和队列判定。
