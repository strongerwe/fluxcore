# BUG-012 · 同机多实例验证

2026-12-25 · **用户验收通过，已关闭并归档** · [已确认设计](design-confirmation.md) · [验收场景](specs/rocketmq-client-identity/spec.md)

## 复现与改动

[旧版故障](../2026-12-25-fix-flash-quota-recovery/review.md)中，同机两个 JVM 共用相同客户端 ID，发放 5 笔仅完成 3 笔。原测试只看连接数，无法发现两个连接身份相同。

[MqClientIdentity](../../../../fluxcore-reliable-message-starter/src/main/java/io/fluxcore/reliable/MqClientIdentity.java) 在启动前为每个客户端原有的通道角色前缀追加 UUID。ReliableChannel 的生产和消费端、SearchPublisher 及 SearchApplication 均使用同一规则。未修改业务组、订阅、权限、主题或位点。没有新运行时依赖。重连复用对象，不在消息循环中生成 ID。

## 实测证据

隔离 MySQL 8.4、Redis 7.4、RocketMQ 5.3.2 和 Elasticsearch 8.19.26。独立构建副本只重定向搜索端的 NameServer 与 ES 地址，营销通过配置选用隔离依赖。以合成的受理和 Outbox 数据启动验证，未对日常库注入故障。

| AC | 实验 | 观测 |
| --- | --- | --- |
| 1201 | 同机两个 Marketing JVM，同一发放组，两个队列 | 两次间隔至少 10 秒的 consumerStatus 均显示 Rebalance OK，队列 0、1 各有一个不同的持有者。两次积压、在途均为 0。首批 30 笔逐人匹配 |
| 1202 | [构造测试](../../../../fluxcore-reliable-message-starter/src/test/java/io/fluxcore/reliable/MqClientIdentityTest.java)覆盖七条交易通道和两条搜索链路，同 IP 下各构造两对生产者与消费者 | 36 个 SDK 客户端 ID 互异，重复读取稳定，原组名保留。测试验证 SDK 构造，生产入口由代码审查和下述集成验证覆盖 |
| 1203 | 注入 20 笔后缩至一个进程，重启第二个进程，再重投首批 30 笔 | 20 笔完成，组内身份数 2 → 1 → 2，仅保留存活进程原身份。重投后首批仍为 30 条权益与 30 条 Inbox，队列排空 |
| 1203 | 两个 Search JVM，分别按商品和订单域通过 SearchPublisher 投递版本 99992，再投 99991 | 每组各有两个不同客户端 ID。两域 Outbox 均 SENT，ES 保留 99992，两个消费组积压和在途均为 0 |
| 1204 | 隔离库存账号读取营销发放主题 | Broker 返回 code 1 且含明确的 AclException 和目标主题。首次脚本假定 code 16，改为核验具体权限拒绝原因后复测通过。拒绝测试未修改正式权限 |
| 1204 | 两个新版营销进程退出后，使用变更前的单个营销 JAR 加入原组 | 另 10 笔完成。原组两队列位点分别追至 146、144，积压和在途均为 0，冲突记录 0。位点包含此前集成测试消息 |

## 构建与边界

- JDK 25。运行 `mvn -o -pl fluxcore-marketing,fluxcore-search,fluxcore-product,fluxcore-order,fluxcore-payment,fluxcore-inventory -am test`，启用隔离营销及消息测试。首轮 52 项中 32 通过、20 跳过。按模块启用专用环境后逐个运行 `mvn -o -pl fluxcore-<模块> -am test`，补齐商品 6、库存 9、订单 3、支付 1、搜索 1。合计 52 个不同用例通过。搜索重试耗尽用例使用独立 Broker 和模拟 ES，乱序投递另用真实 ES。
- 首次临时副本打包缺少 adapters，补齐后 Marketing 与 Search 独立构建成功。未覆盖运行中 JAR。首轮受限环境的 SDK 日志文件写入受限，后续本机隔离运行正常。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaOverrides.java` 通过，163 个 Java 文件均无违规。OpenSpec 严格检查和差异检查通过。
- 实际双进程覆盖营销与搜索。未逐通道演练其他交易服务的多 JVM、生产网络分区或同进程断网重连。搜索正向测试用隔离管理账号，不代表生产权限验证。API 和前端未改变。该轮隔离验收时尚未切换日常应用。
- [运行与回退](../../../../doc/local-infrastructure.md#同机多实例消息检查)需保留原组，逐步替换。禁止让多个旧实例同机争用同一客户端标识。

## 12 月 25 日本机切换复核

Marketing 已运行含 BUG-012 修复的验收版本。对提交 361dfb06 建独立完整构建目录，执行 `mvn -o -pl fluxcore-product,fluxcore-inventory,fluxcore-payment,fluxcore-order,fluxcore-search -am package`。受限环境中 Mockito 无法附加到测试进程，改用本机隔离构建后成功。共 42 项，22 项通过、20 项跳过，无失败。未启用需专用环境的测试，未向日常库写入故障数据。

通过 IDEA 原运行配置依次重启 Search、Product、Inventory、Payment、Order，逐个核对健康及启动日志后再切换下一项。六个服务分别记录 2、1、2、2、7、4 个消息客户端标识（最后一项为 Marketing），共 18 个，全部唯一。十个后端健康接口均返回 UP，两端首页均为 HTTP 200，商城公开秒杀列表返回 OK。

切换前后使用 `mqadmin consumerProgress` 比较消费组清单，9 个组保持不变。切换后逐组用 `consumerConnection` 匹配新实例身份，均为一个在线消费者，逐组 `consumerProgress` 的 Diff Total 和 Inflight Total 均为 0。仅反映检查时点，未改位点、组名和权限。若回退，使用本机 .fluxcore/day8/roll/backup 中对应的切换前 JAR，逐个恢复并复核原组。Product 原为 IDEA 类路径启动，回退时需同时恢复匹配版本的共享组件及模块类路径。
