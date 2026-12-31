# 整单售后 v1 实施与隔离评审

2026-12-30 · [联合设计](design.md) · [确认记录](design-confirmation.md) · [任务](tasks.md)

开发基线 0.0.1-SNAPSHOT / a2587721。已完成主要实现和隔离联调，尚未进行日常切换或人工验收。原始评审文件与 baseline/v1 保持一致。

## 实现与入口

- Order 的 AfterSaleController、AfterSales 处理分端请求、资格、同一订单锁、请求摘要、历史、审核和寄回。FulfillmentMapper.xml 在原查询中排除冻结单，发货也在订单锁后检查。SaleResults 匹配原命令和版本。确认前的申请可以撤回，审批后不自动结案。
- Payment 的 RefundConsumer 核对原成功流水。Inventory 的 RestockConsumer 依 SKU 升序核对原确认与扣减，再记整单回补。SaleEvents 和 ReliableChannel 分四条通道处理事务发件、收件去重、租约和冲突。按至少一次投递设计。
- Gateway 与 Order 按端匹配，User 分开授予读、审、验。见 [后台契约](../../../../doc/api/admin.openapi.yaml) 和 [商城契约](../../../../doc/api/mall.openapi.yaml)。
- Mall 从首页昵称 → 我的订单 → 查看详情 → 售后服务。Admin 从工作台或顶部交易中心 → 售后管理，手机从后台导航进入。两端各自的 orders/SaleView.vue 只持久化按主体和目标区分的待核查请求号。只读核查不重发写入。StockDrawer 显示售后回补。

## 复核结果

使用隔离 MySQL 的 as13_order、as13_payment、as13_inventory、as13_product 和专用用户库，独立 RocketMQ、合成订单、Chrome、8173/8174 双端、31080 网关、31085 Order、[::1]:31081 Auth。隔离副本替换了本机端口。没有操作日常数据、开关或账号，没有做性能压测。

| 覆盖 | 实测 |
| --- | --- |
| AC-2001–04 | 未发货仅退款，已签收退货退款，在途申请 409。数据库按签收时间加 168 小时比较截止前 1 微秒、等于、之后，结果 1/0/0。两个并发申请 201/409，同号重放 200，换原因 409，回执可查。21 条以上历史按 20 条翻页。 |
| AC-2005–06 | 撤回和审核竞争 200/409，缺驳回原因 400，原运单复用 409。只读退运单仅尾四位。验收损坏转 REVIEW，未触发退款及回补。 |
| AC-2007–10 | 首批两案 8 条命令与回执重新投递，均 SENT、尝试两次，退款仍为 2 笔 4000 分，回补仍为 2 件。关闭新增后旧案审核 202 并完成，禁止新增，处理前后发货均 409。无匹配案件的 4 条隔离测试回执只记录 UNMATCHED_RESULT。 |
| AC-2011–14 | 实付 2000 分收到 1999 分命令产生 RefundConflict，新增退款 0 笔。独立双 SKU 夹具 5/6 回补为 6/8，预占 1/0 不变，重投仍仅两行。第二行超限整单零回补。临时触发器让末行流水失败，两行均回滚，解除后 MQ 重试成功。此夹具不计入正常订单。 |
| AC-2015–16 | 直连和经网关双向混用令牌均 401。只读审核 403。观测到 1 条锁等待后将隔离管理员降为只读，审核 403，案件仍待审、命令数 0，已恢复 ADMIN。 |
| AC-2017–19 | 从实际入口走完两端、顶部、侧栏及手机抽屉。取消默认焦点、Esc 返回、360/375/768/1440 宽度无横向溢出。模拟丢弃申请 201 响应，按原号恢复，申请 POST 仅一次。只读账号无写按钮。发现带筛选参数重登回到登录页，已限制合法参数并复测刷新详情和返回列表保留订单号。 |

最终按案件号关联退款、库存流水及原订单，4 笔完成共 8000 分，4 件回补，原单均 PAID，预占均 CONFIRMED。另有 1 笔待核对、1 笔驳回、22 笔撤回，均无退款或回补时间。Order 12 条发件均为 SENT（含 4 条故障夹具）。EXPLAIN 命中 guard_order_id、ix_state 与 ix_case。早期隔离启动因直接访问事务代理字段失败，改为方法调用后重启成功。临时下单脚本连续两次支付时按单次计数导致断言失败，已按实际订单号分开核账。

## 可重复检查

- JDK 25.0.2。执行 `mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaBraces.java`、`java scripts/CheckJavaOverrides.java`，187 个文件均零遗漏。
- `mvn -q -pl fluxcore-order,fluxcore-payment,fluxcore-inventory,fluxcore-user,fluxcore-gateway -am test` 退出 0。主模块本轮 Surefire 报告 70 项中 24 项跳过，零错误、零失败。新增 AfterSalesTest 三项通过。真实中间件验证单独执行。
- Node 24.22.3、pnpm 11.25.0。分别执行 pnpm run lint、typecheck、format:check、test:unit、build 均成功。Admin 76 项，Mall 52 项。OpenAPI 两份经 js-yaml 解析，OpenSpec 严格校验通过。
- [浏览器脚本](../../../../scripts/check-after-sales.cjs) 需要上述隔离端口、独立 Playwright 和 Chrome、test_buyer 和 test_admin、已签收且可退的全新隔离订单。设置 FLUXCORE_SALE_TEST=isolated、FLUXCORE_TEST_PASSWORD_FILE 指向本机隔离凭据文件、FLUXCORE_TEST_ORDER 指向该订单，再运行 node scripts/check-after-sales.cjs。脚本会实际申请、模拟响应丢失、审核、寄回和验收，每次使用新单。

## 未覆盖与切换限制

未完成独立仅审核和仅验收账号各自的全链路、跨买家实测、Broker 故障与双实例缩容、死信耗尽、迁移中断及真实提交断连。浏览器丢响应仅模拟 HTTP 层。时间边界使用 SQL 表达式，未在微秒边界实际提交 HTTP。尚无日常环境或用户验收结论。不得据此归档。

日常切换需另行授权。先备份并验证 Order V6、Payment V2、Inventory V4，配置专用主题及最小 ACL，统一升级所有发货写实例。保留现有依赖并启用 after-sales-local，User 的 fluxcore.after-sales.readers、reviewers、inspectors 按需分别授权，双端 VITE_AFTER_SALES_LOCAL 控制入口。确认消费和既有冻结正常后才开启 Order 的 fluxcore.after-sales.accept-new。回退只关闭新增，保留旧案处理、冻结、回执和审计，禁止删除账本、自动冲正或回退到无冻结判断的发货版本。

## 3.2 追加评审 · 2026-12-30 晚间

上节未覆盖项为首轮记录。本轮沿用确认版 v1，在同一隔离 MySQL 上新建 4 笔各 2000 分、1 件的合成订单。重建独立 RocketMQ 及 11 个主题，未改日常环境。以下数字仅统计本轮。

| 场景 | 操作和证据 | 最终业务事实 |
|---|---|---|
| 权限与归属 AC-2003、2006、2015–16 | 买家乙以独立账户查询资格、申请、查看详情、撤回他人案件均为 404。验收员审核 403，审核员验收 403。审核员仅见尾四位，验收员在待验收时可见完整退运单。合法审核 200、验收 202。 | COMPLETED，退款 1 笔，回补 1 件 |
| 提交结果未知 AC-2004、2007–08 | 仅本次 Order 使用单连接池和本机 TCP 转发。保留 MySQL TLS，独立连接在回传数据库响应前查询动作请求号，见到已提交记录后断开原连接。驱动报 CommunicationsException，审核 HTTP 503。原审核人查回执 200，另一员工查同号 404。测试端显式同号同内容重放 200，原案继续处理。 | 审核记录仅 1 条，COMPLETED，退款 1 笔，回补 1 件 |
| 双实例缩容与 Broker 故障 AC-2007–08、2011 | Payment 31086 和 31186 同组。mqadmin consumerConnection 验证两个不同客户端，处理前两案后缩至 1 个。暂停专用 Broker，审批 202 后第一次投递为 MQClientException，原事件保持 PENDING，订单停在 REFUNDING。恢复 Broker 后第二次投递成功。 | COMPLETED，退款 1 笔，回补 1 件。退款消费组 Diff 和 Inflight 都为 0 |
| 消费耗尽 AC-2008、2011–12、2019 | 隔离 Payment 临时触发器仅对目标订单使退款金额约束失败。消费日志同一消息 attempt 0 至 5。mqadmin topicStatus 核对 %DLQ%fc_payment_refund_v1 队列 0 位点 [0,1)，queryMsgByOffset 核对标签 RefundPayment、案件 AS9BB4BD773B5A486E87184130FD8BB0E1、Reconsume Times 6。 | REFUNDING，退款与回补均为 0，未下发回补命令。超过 60 秒重新进入两端都有待核对提示，无重复提交按钮。未补投死信 |

**核账方法**。在隔离库运行期间执行下列只读检查。按订单分别使用一致性快照，检查原支付、确认预占、审批次数、原命令、结果收件、退款和实物流水。四单原交易均 PAID，原预占均 CONFIRMED，累计退款 6000 分、回补 3 件。死信单保留未决状态，不能按普通队列积压为零推断全部完成。

```sh
python3 scripts/check-after-sales-faults.py \
  --roles FC21A9814B59D54C418397E904AD08CB75 \
  --commit FC579085F1E1F64320B5D94764ADCDE2DD \
  --broker FC68AB9B6EB7E34536A723D20B72EFF60E \
  --dlq FC3D41AA3B71BE4F82A93017775949B8C5
```

**迁移中断演练**。另建三个隔离空库，依次加载至 Order V5、Inventory V3、Payment V1。库存增加一行非空样本。各自执行新版本至 after_sale_outbox 之前断开迁移会话，此时新表数分别为 3、1、1。新会话核对已建表及主键后仅执行剩余 DDL，最终新增 6、4、4 张表，原表 CHECKSUM 逐项一致。此结果覆盖语句间中断，不覆盖单条 ALTER 执行中宕机，也不表明整份脚本可直接重跑。恢复时先核对已提交的结构、索引及 CHECK，存在差异就停止并从备份比对。

**边界与恢复**。初次测试脚本按买家昵称等待超时，改为校验真实 /me 登录名和第二买家 ID 后复跑通过。故障仅注入审核提交路径和模拟退款消费端。Broker 演练使用进程暂停与恢复，未模拟磁盘损坏。触发器已移除并核实不存在。隔离 MQ 为一次性容器，关停后仅保留死信核查证据与隔离库原案，不保留可消费的队列。日常切换、人工验收和归档仍待决定。

## 2026-12-31 本机日常切换

用户明确授权“允许切换日常环境”。本次仅切换本机，人工验收仍待完成。

- 从 1907eaae 的源码副本补齐 adapters 后，用 JDK 25 执行 `mvn -o -pl fluxcore-inventory,fluxcore-order,fluxcore-payment,fluxcore-user,fluxcore-gateway -am package -DskipTests` 成功。本轮未重跑完整测试。
- 备份三库和 Broker ACL 并校验 SHA-256，未做整库恢复演练。执行 Order V6、Payment V2、Inventory V4，新增 6、4、4 张表。切换前后 11 笔订单和 2 条履约记录的合并摘要一致。
- `docker compose config --quiet` 通过。同步运行中 Broker ACL 和 Compose 模板，四个主题可见。IDEA 重启 Payment、Inventory、Order、User、Gateway 和双端。最终四个消费组各一个客户端，积压均为零。
- Chrome 经实际认证进入后台，先验证只有售后读权限，再验证 local_admin 具备 read、review、inspect。工作台入口、侧栏及列表 GET 200 通过。商城首次按待发货筛选无记录，改从全部订单进入已支付详情。开启新申请前资格返回 DISABLED，开启后同一订单返回 UNSUPPORTED_PROMOTION，符合营销订单限制。
- 本次未提交业务写请求。售后、退款、回补均为 0 行。普通订单的首次申请、审核、退款及回补仍需人工验收。回退步骤见 [整单售后联调](../../../../doc/local-infrastructure.md#整单售后联调)。

## 2026-12-31 人工验收通过

切换后按授权新建两笔普通直购订单，每笔 69.99 元。两笔模拟支付成功且库存已确认，未使用营销权益。第一笔保留待发货，第二笔完成模拟发货和签收。通过商城订单列表分别进入详情，确认显示“申请仅退款”和“申请退货退款”。交付验收样本时尚未提交售后申请，原 11 笔订单与履约记录摘要不变。

用户随后明确回复“确认验收”，任务 3.3 完成。验收后按两笔样本单号只读复查，均未查到售后案件。日常样本仅证明入口可用，退款与回补的自动化核账证据见上文隔离评审。
