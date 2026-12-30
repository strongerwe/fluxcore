# 订单履约 v1 实施评审 · 2026-12-30

[设计确认](design-confirmation.md) · [任务](tasks.md) · [开关与回退](../../../../doc/local-infrastructure.md#订单履约联调)

已完成实现及定向验证，待补完整环境回归和人工验收。设计原文与 baseline/v1 保持一致，审批状态以确认记录为准。

## 实现检查

- Order V5 为每个订单保留一行物流及审计。FulfillmentMapper XML 复用资格判断，授权范围与状态先于分页。FulfillmentService 先锁订单再复核，重放不覆盖原运单，签收按本人限制。交易状态继续为 PAID。
- OrderRoute、AdminGateway 和分端 Controller 处理入口，User 单独授予履约权限。发货要求管理员同时具有两项权限。Admin 的 FulfillmentView 和 Mall 的 OrdersView 仅在开关开启时提供操作。两份 OpenAPI 已用 js-yaml 解析并核对路径。

## 验证证据

|场景|本次结果|
|---|---|
|1901–02|独立 MySQL 8.4 执行 V1–V5。合成已支付单、零元单、等待库存、权益核销、关闭后到账和核对异常通过。直接构造回执落库状态。|
|1903–05|并发同单同内容返回 201 和 200，修改物流和占用运单被拒。发货前签收、非本人访问、重复签收、审计失败回滚通过。浏览器分别丢弃两次成功响应，仅按单查询恢复。|
|1906–08|分页、订单归属、地址隔离、路径分端和权限组合通过。双连接等锁后用授权替身模拟撤权，未写入。真实登录验证管理员可发货、只读员工在待发货单上无发货按钮。|
|1909–11|Chrome 从工作台、顶部交易中心、侧栏、手机抽屉进入发货管理。Esc 关闭保留草稿。买家经个人中心进入我的订单，取消签收不写，确认后返回保留筛选。375 和 1360 像素宽度无横向溢出。正常和丢响应两轮脚本均通过，每轮仅发货和签收各一次。含前期联调共 4 个不同浏览器测试订单，4 行履约，均由订单本人签收，交易状态均为 PAID。|

### 复核命令

- 根目录执行 `mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`，再执行 `java scripts/CheckJavaBraces.java` 和 `java scripts/CheckJavaOverrides.java`，180 个文件均零违规。
- `mvn -q -pl fluxcore-order,fluxcore-user,fluxcore-gateway -am test` 通过，常规运行按条件跳过依赖外部环境的测试。另将 FLUXCORE_ORDER_SETTINGS 指向隔离库 fulfillment_test 的私有配置，设置 FLUXCORE_FULFILLMENT_TEST=isolated，执行 `mvn -q -pl fluxcore-order -am test -Dtest=FulfillmentTest -Dsurefire.failIfNoSpecifiedTests=false`，4 项全通过。
- 两端分别执行 `pnpm run format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test:unit`、`pnpm build`。Admin 74 项，Mall 51 项，均通过。
- `node scripts/check-fulfillment.cjs` 需 Playwright 和 Chrome，专用 Admin/Mall 8174/8173、Gateway/Auth/User/Order 31080/31081/31082/31085，测试身份 test_admin、test_read、test_buyer。设置 FLUXCORE_FULFILLMENT_TEST=isolated、FLUXCORE_TEST_PASSWORD_FILE 和 FLUXCORE_TEST_ORDER，另留一笔待发货单供只读检查。每轮更换买家合成待发货单，FLUXCORE_DROP_RESPONSE 分别设为 false 和 true。

## 待办与回退

隔离副本替换端口并停用 MQ 传输，未运行真实消息乱序、完整支付取消与搜索链路。隔离 Order 账号缺少旧预览清理所需 DELETE 权限，定时清理报错，未扩权。仍需补验真实回执、直连服务跨域拒绝、会话中途撤权、关闭功能后旧链路和人工验收。未做性能压测。

隔离进程与专用数据库容器已停止，保留数据。日常环境未迁移、未授权、未切换。后续若开启，回退先停发货、关闭两端入口和服务开关，保留 V5 表。

## 追加联调与日常切换 · 2026-12-30

用户确认允许日常 Order 库 V5、local_admin 履约读写及相关服务和前端重启，不对历史订单执行发货或签收。以下记录更新前一轮的环境状态。

- AC-1901–05：专用 RocketMQ 5.3.2、MySQL 8.4 及启用真实库存传输的 Order 隔离副本。构造已支付、库存 RESERVED、版本 1 的订单和对应命令记录，经 mqadmin 向库存回执主题发送合成 InventoryConfirmed，实测 CONFIRMED、版本 2，收件箱 1 条。运行双端脚本，发货 201、收货 200。重投同事件后版本仍为 2，收件箱和签收各 1 条，库存核对标志仍为 0。回执由测试程序构造，未串联真实库存和支付生产端。
- AC-1907–09：同一轮分别请求隔离 Gateway 和直连 Order，员工访问履约、买家访问本人订单各返回 200，两种身份互换均为 401。发货弹窗打开后将合成员工角色降为只读，提交 403，发货按钮消失，履约行数 0。已恢复测试角色，隔离进程和容器已停。
- AC-1911：独立旧交易测试库执行 V1–V5 后，设置 FLUXCORE_ORDER_TEST=isolated 并指定测试库配置，执行 `mvn -q -pl fluxcore-order -am test -Dtest=OrderTransactionTest -Dsurefire.failIfNoSpecifiedTests=false`，3 项全通过，含先释放后预占、支付到期关闭、营销与库存条件。未覆盖完整停开关后的浏览器支付取消和搜索链路。
- 日常库迁移前检查无长事务、无未完成交易和待发送订单消息。按单事务备份后限时执行 V5，新表有主键、唯一键、外键和两条 CHECK。仅为 Order 应用增加该表 SELECT、INSERT、UPDATE。旧订单 11 笔，迁移前后全字段校验一致。日常 Order 账号已有旧预览清理权限。
- IDEA 分批重启 User、Order、Gateway。先仅为 local_admin 启用 fulfillment:read，登录验证权限及列表均返回 200，6 笔待发货。再启用 fulfillment:ship，重启 User 和双端。启动脚本、私有配置与数据库备份仅保留在本机忽略目录中。
- 日常 Chrome 验证：local_admin 登录后同时具有履约读写权限，从工作台进入发货管理，侧栏可见，6 笔待发货，能打开并取消整单发货弹窗。商城首次使用旧脚本中的过期登录名未通过，改用项目当前配套测试账号配置后，从个人中心进入我的订单，待发货、待收货和已完成筛选均返回 200。未执行日常订单写请求。复查旧订单校验值不变，履约表 0 行。User、Order、Gateway 健康状态均为 UP。
- 任务 3.1 保留人工验收。回退时按上述顺序停写、关闭入口与服务开关，保留 V5 及审计记录。性能压测仍暂停。

## 人工验收通过 · 2026-12-30

用户在本机切换和双端联调后明确回复“验收完成”。订单履约 v1 的任务 3.1 完成，5 项任务全部完成。验收范围为后台整单模拟发货、商城本人确认收货及相关权限和异常恢复。前述证据和验证边界保留，未补跑关闭开关后的完整支付、取消与搜索浏览器链路。性能压测继续暂停。
