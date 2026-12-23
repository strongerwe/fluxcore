# 工作日报 (Daily work report)

> 在完成每天的工作任务时在此处生成对应的工作日志，如若存在没有完成的工作项或次日需要关注的注意事项需要列到次日的工作待办中

## 2026-12-18 · Day 1 工程初始化、双端认证、人员管理与商品中心

[个人技术学习笔记与 10 道模拟面试题](doc/study/2026-12-18.md)

**今日结论**　FluxCore 已能从空 Maven 缓存构建，八个应用可独立启动。首个变更 `initialize-project` 已验收、归档并推送至 `0.0.1-SNAPSHOT`，该阶段工程提交截至 `37f6880`。随后完成双前端初始化、后台人员权限管理和商城消费者注册。Admin 与 Mall 已分别跑通 OAuth 2.0 授权码登录、OIDC 身份校验和独立退出。后台商品维护与商城浏览已联调，三个体验 Bug 已由用户验收关闭。截至 12 月 18 日收尾，商品中心尚未归档，交易流程尚未实施。

### 交付与验收

| 工作项 | 实际结果 | 证据 |
| --- | --- | --- |
| 工程结构 | 根工程聚合 11 个子模块，包括独立 BOM、两个普通库和八个应用。JDK 25.0.2、Maven 3.9.9 | [工程骨架验证](openspec/changes/archive/2026-12-18-initialize-project/scaffold-verification.md) |
| 本地环境 | 六个容器承载五类中间件。MySQL 查询、Redis 认证、RocketMQ 注册与 ACL、Nacos 登录与外部库、ES 集群健康均通过 | [环境管理手册](doc/local-infrastructure.md) |
| 公共组件 | 统一响应与错误码、TraceId、异常脱敏和八字段消息信封。公共库无外部运行时依赖 | [公共组件验证](openspec/changes/archive/2026-12-18-initialize-project/foundation-verification.md) |
| 最终构建 | 空缓存执行 `mvn clean verify` 用时 45.716 秒。16 项测试全部通过，失败、错误、跳过均为 0。八个 JAR 的健康检查另行通过 | [验收报告](openspec/changes/archive/2026-12-18-initialize-project/review.md) |
| 规范与协作 | 完成 19 项实施任务、14 个验收场景，归档为 5 份主规格，严格校验全部通过 | [主规格](openspec/specs/) · [工作流](doc/FluxCore-OpenSpec工作流说明.md) · [快捷指令](doc/Fluxcore-Agent操作快捷指令.md) |

### 技术复盘

**1. 检查 Maven 实际使用的 JDK。** 终端 `java -version` 显示 25，但 Homebrew Maven 在未设置 `JAVA_HOME` 时使用 23。交互终端配置生效后，自动化命令仍需显式指定 JDK。根 POM 增加 Enforcer 后，JDK 23 在 validate 阶段退出 1，JDK 25 通过。以后先看 `mvn -v`，再排查编译器或依赖。

**2. 用最终解析结果评审版本。** Boot 3.5.11 默认管理 Connector/J 9.6.0，项目 BOM 显式保留 8.0.33，并已连通 MySQL 8.4.13。Alibaba BOM 将 RocketMQ 客户端和 ACL 解析为 5.3.1，Broker 为 5.3.2。授权状态查询已通过，消息收发、重试和重复消费仍需专项实验。版本调整前对照 `help:effective-pom`、`dependency:tree` 和[版本验证记录](openspec/changes/archive/2026-12-18-initialize-project/version-matrix.md)。

**3. 先排查容器进程权限，再考虑重建。** Redis 首次启动无法读取配置文件，修正配置文件属主后恢复。RocketMQ Broker 无法写入新卷，按容器运行用户设置卷目录属主后成功注册。两次修复均保留数据卷。今后先查日志、运行用户和挂载路径，避免误删已有数据。

**4. 分别验证线程上下文和响应式上下文。** 在接入过滤器前，MVC 和网关的测试都暴露了追踪头缺失。MVC 在 finally 中恢复 MDC，网关用 Reactor Context 传递标识。两套运行栈各发起 12 个并发请求，响应头、响应体与日志标识一致。后续接入真实路由时仍要核对下游收到的标识。

**5. 区分服务就绪与外部依赖可用。** [启动检查脚本](scripts/check-services.py)验证应用可独立启动，并模拟端口冲突。第二个实例退出后，原网关仍返回 UP。另行检查 ES 时匿名请求返回 401，认证请求返回 200 且集群为 green。后续故障排查应分别记录应用状态、认证结果和业务请求结果。

### IDEA 后端调试验证

2026-12-18 提前完成 Day 2 的开发环境验证。在 IDEA 中以 Debug 模式分别启动两个 Spring Boot 配置，启动日志均显示 Java 25.0.2。向各自的 `/actuator/health` 发送带 `X-Trace-Id` 的 GET 请求，在过滤器日志行设置仅暂停当前线程的一次性断点。

| IDEA 配置 | 端口 | 断点与栈顶方法 | 局部变量 id |
| --- | ---: | --- | --- |
| GatewayApplication | 18080 | [GatewayTraceFilter.filter](fluxcore-gateway/src/main/java/io/fluxcore/gateway/GatewayTraceFilter.java#L40) | `idea-day1-gateway` |
| AuthApplication | 18081 | [MvcTraceFilter.doFilterInternal](adapters/mvc/src/main/java/io/fluxcore/mvc/MvcTraceFilter.java#L47) | `idea-day1-auth` |

两次均观察到目标线程暂停，另一个服务保持运行。恢复后原请求完成，后续请求使用新的标识。两个服务各验证断点前、断点命中并恢复、恢复后三次请求，合计 6 次均返回 HTTP 200 和 `{"status":"UP"}`，响应头仅有一个追踪标识，与请求及日志一致。共享 MVC 源码断点生效，临时断点已清除。本次为分别直连两个服务，未验证网关转发或真实认证。

### 后台人员管理与最终回归

- Auth 负责登录、发令牌和撤销会话，User 持有员工账号、角色、会话版本与审计。Gateway 限定后台路由。Admin 已接入员工查询、创建、编辑、授权、撤权和启停。见[后台主规格](openspec/specs/admin-access/spec.md)。
- 两个独立浏览器会话验证了撤权后写入 403、停用后旧令牌 401、编辑冲突 409。IDEA 暂停 Auth 内省线程后人员写入 503，恢复后查询确认无新增记录。默认模式八个服务健康检查通过。
- 后端 45 项、Admin 38 项、Mall 16 项，共 99 项测试通过。两个前端均可独立构建与预览。已完成[逐项评审](openspec/changes/archive/2026-12-18-secure-web-access/review.md)和[复审](openspec/changes/archive/2026-12-18-secure-web-access/review-v2.md)，归档 secure-web-access。测试员工保留停用状态及审计。

### 2026-12-18 · 追加验证

- [内省性能对照](openspec/changes/archive/2026-12-18-optimize-introspection-client/review.md)中，固定路由 32 并发热查询中位数从 1050 ms 降到 55.5 ms，复测 37 ms。两轮优化后均无失败，历史单次 503 仍无直接证据。
- [本机服务发现](openspec/changes/archive/2026-12-18-discover-admin-services/review.md)已完成。后端最新 50 项测试通过。停止 User 时网关返回 503，IDEA 恢复后原令牌读取成功。
- [商城身份联调](openspec/changes/archive/2026-12-18-add-mall-identity/review.md)完成。MySQL 新增消费者目录，Auth 独立 /mall 上下文，Gateway 与 User 各自校验[本人接口](doc/api/mall.md)。中文注册、重名冲突、跨端拒绝、跨标签退出和后台保留会话已验证。
- 该阶段后端 55 项、Mall 30 项、Admin 38 项测试通过，合计 123 项。

### OAuth 登录与 JWT 签名验收

- **登录与签发**　两端使用独立客户端、回调和发行方。Auth 校验 PKCE S256，按身份域使用独立 RSA 密钥签发令牌。前端校验回调 state、ID Token 签名与 nonce。错误回调被拒，同一授权码只能成功兑换一次。见[协议验证](openspec/changes/archive/2026-12-18-secure-web-access/m3-verification.md)。
- **业务访问**　Gateway 和 User 各自验证访问令牌，User 逐次内省并核对主库。真实双端令牌互换在两条路径均返回 401。另用临时密钥复测正确签名但声明错误返回 401、身份有效但缺少范围返回 403。两项验签单测均通过，已包含在当日测试总数中。
- **退出与边界**　同一浏览器退出商城后，两个商城标签页同步退出，后台仍可进入人员管理。已撤销的令牌重放返回 401。当前密钥与授权记录只保存在本机 Auth 进程内，重启需重新登录。生产持久化和密钥轮换尚未验证。

[学习专题与复现实验](doc/study/2026-12-18.md#10-从点击登录到-jwt-验签) · [双端浏览器验收](openspec/changes/archive/2026-12-18-add-mall-identity/review.md)

### 商品中心与晚间验收

- Admin 已支持类目、品牌、SPU、SKU、分价和发布，Mall 支持匿名搜索、详情和规格切换。停用低价款后起价从 199 元变为 229 元，下架后详情返回 404。库存和成交价快照留给后续服务。
- [实施与验证](openspec/changes/archive/2026-12-19-add-product-catalog/verification.md)覆盖真实 MySQL 并发、审计回滚、锁后撤权和万款查询。后端 70 项中累计通过 69 项，未运行会向日常人员库写入数据的 StaffTransactionTest。前端最近回归 Admin 48 项、Mall 33 项通过。
- [BUG-001 至 BUG-003](doc/FluxCore-Bug防复发清单.md)均已验收关闭，涵盖编码输入、放弃修改弹窗和商城搜索框。增加双端原生弹窗静态检查和商城 24 个布局场景的浏览器回归。
- 截至 12 月 18 日收尾，商品中心任务 23/23，整体归档仍待确认。开发分支已推送至 `358294d6`，晚间四笔提交尚未合入 main。详见[商品并发与查询复盘](doc/study/2026-12-18.md#11-商品并发与查询)。

### 2026-12-19 · Day 2 建议待办

- [x] 12 月 19 日完成商品中心整体验收、规格同步与[归档](openspec/changes/archive/2026-12-19-add-product-catalog/archive-summary.md)。
- [x] [库存中心](openspec/changes/archive/2026-12-19-add-inventory-management/archive-summary.md)完成联合设计、实施、验收和归档。
- [x] [后台中心导航](openspec/changes/archive/2026-12-19-group-admin-navigation/archive-summary.md)验收归档，BUG-004 已关闭并补充防复发规范。
- [x] 对比固定路由与服务发现的持续负载，覆盖指纹到期窗口。
- [x] 梳理订单、库存、支付各自的数据、状态和事件。消息版本对比与幂等实验单独规划。

## 2026-12-19 · Day 2 库存中心、后台导航与路由持续负载

[技术学习笔记与 10 道面试题](doc/study/2026-12-19.md) · [交易状态与事件梳理](doc/FluxCore-交易状态与事件.md)

**今日结论**　商品中心、库存中心和后台中心导航已验收归档。后台可按 SKU 建账、调整和查看流水，商城按公开规格展示可售状态。订单预占、确认、释放已经过库存本地事务验证。订单、支付和消息实际投递仍待实施。

### 交付与验收

- [商品中心](openspec/changes/archive/2026-12-19-add-product-catalog/archive-summary.md)同步商品目录及后台权限规格，补齐前一日技术复盘。
- [库存中心](openspec/changes/archive/2026-12-19-add-inventory-management/archive-summary.md)完成 11 项任务。关联构建 63 项中通过 57 项、6 项 User 条件用例未启用。库存 14 项全部通过，隔离 MySQL 验证 100 单争一件仅一单成功、跨 SKU 整单拒绝及事件写入失败回滚。
- [后台导航](openspec/changes/archive/2026-12-19-group-admin-navigation/review.md)完成 5 项任务。Admin 53 项单测通过，375、960、961、1440 像素验证工作台、顶部中心切换、侧栏或手机抽屉。BUG-004 已由用户验收关闭，开发约束和模板加入真实入口回归。
- OpenSpec 10 份正式规格通过严格校验。没有在途变更。

### 技术复盘

固定路由与 Nacos 同时运行 140 秒，各 1,400 次查询全部成功。P95 分别为 21.00 和 21.81 ms。全部 15 次超过 100 ms 的请求集中在两次 60 秒复核窗口，Auth 内省阶段最高 389 ms，分页最高 8 ms。现象与机器密钥到期复核一致，尚无逐次 BCrypt 执行证据。两组共享服务，第二个窗口与本机测试启动重叠，未测生产容量。Auth 专项测试本机重跑 2/2 通过。

库存调整须同时验证余额、流水、回执和事件。支付到账与库存确认分开跟踪，超时与到账竞争依靠订单条件更新和事后对账。交易状态文档标明了已实现的库存边界和仍待评审的协调流程。

### 遗留问题及次日待办

- [ ] 设计收货地址与购物车的账号隔离、重复加购及失效商品处理。
- [ ] 独立规划消息版本兼容、投递失败恢复与消费幂等实验，验证支付晚到及退款对账。
- [ ] 补充移动端真机与独立只读账号回归。本轮权限收窄使用模拟响应，最后一次商城复测使用单规格商品。

## 2026-12-20 · Day 3 从购物车到订单预占

[技术学习笔记与 10 道模拟面试题](doc/study/2026-12-20.md)

**今日结论**　买家可以从商品详情或购物车进入结算，核对地址、金额并提交，在“我的订单”找回结果。库存预占成功后订单进入待支付，超时会发起释放。授权员工可从交易中心按单号核对脱敏快照。订单 V1 已验收，模拟支付和主动取消尚未接入。

### 交付与验收

| 开发分支提交 | 交付 | 状态 |
| --- | --- | --- |
| `d62799ba` | [收货地址](openspec/changes/archive/2026-12-21-add-mall-addresses/review.md)与[独立购物车](openspec/changes/archive/2026-12-21-introduce-cart/review.md) | 两项各完成 4 个任务，开发验证通过，分别待用户验收 |
| `496d9311` | [订单确认、提交、异步预占与双端查询](openspec/changes/archive/2026-12-20-add-order-checkout/review.md) | 6 项任务完成，用户验收通过。已为本地指定管理员开通查询权限，其他员工仍按名单校验 |
| `5c091b90` | [正式订单规格](openspec/specs/order-checkout/spec.md)及归档 | 4 条需求、11 个场景，8 份设计基线校验通过。OpenSpec 全量严格校验 13/13 通过 |

以上提交已推送至 `0.0.1-SNAPSHOT`。地址与购物车阶段 Maven 41 项通过。订单阶段 Maven 57 项通过、34 项条件测试跳过，Mall 38 项、Admin 55 项通过。两阶段存在重复测试，分开记录。九个应用健康检查通过，Chrome 验证了 375、768、1440 像素宽度及真实导航入口。

### 技术复盘

- **同一次购买有两个重复入口。** 100 次同号并发返回 1 次 202、99 次 200，只有一张订单和一条预占命令。不同确认号提交同一购物车版本时，一次受理、一次冲突。浏览器丢失首次成功响应后按确认号查回原单，只发一次提交。
- **故障位置决定恢复方式。** 隔离库注入 Outbox 写入失败后事务整体回滚。暂停隔离 Broker 时两条命令保留，恢复后两单争最后一件，仅一单进入待支付。推进测试截止时间后，13 张测试订单最终全部关闭，预占归零。25 条命令和 25 条库存回执是整轮实验累计值。
- **查询性能按执行计划验证。** 10 万行测试中，本人订单分页原计划出现 filesort。指定联合索引后改为反向范围扫描。尚无持续负载下的延迟结论。

### 遗留问题及次日待办

- [ ] 从商城首页分别验收地址簿和购物车，覆盖默认地址切换、失效商品、跨账号隔离。通过后分别同步规格并归档。
- [ ] 联合设计主动取消、模拟支付、库存确认与释放，列出回调重复、到账与超时竞争、晚到支付对账的处理方式。评审后实施。
- [ ] 补测真机键盘遮挡、换号后旧响应迟到、持续负载和死信人工重放。保留订单号与 TraceId 作为核对依据。

## 2026-12-21 · Day 4 从下单到支付、释放与营销核销

**今日结论**　主动取消、模拟支付、营销中心、单件秒杀及满减券已验收。今天归档 8 项变更，截至 `a97e3f6d` 已推送 8 笔提交。晚间本地直购、预占、取消和库存释放已跑通。订单预览曾连续 3 次返回 503，重启 Order 后恢复，根因仍待定位。

[技术学习笔记与 10 道面试题](doc/study/2026-12-21.md) · [架构说明](ARCHITECTURE.md) · [路线图](ROADMAP.md)

### 交付与验收

| 范围 | 结果与证据 |
| --- | --- |
| 商城 | [地址簿](openspec/changes/archive/2026-12-21-add-mall-addresses/review.md)和[购物车](openspec/changes/archive/2026-12-21-introduce-cart/review.md)完成验收归档 |
| 交易 | [取消、模拟支付与库存确认](openspec/changes/archive/2026-12-21-complete-order-flow/review.md)已接通。后台支持支付记录查询。关闭后到账进入待核对，未接入真实资金 |
| 可靠性 | [持续负载和支付死信演练](openspec/changes/archive/2026-12-21-verify-trade-reliability/review.md)覆盖重复提交、消费失败及受控重投。BUG-005 已关闭 |
| 营销 | [营销中心及权益交易](openspec/changes/archive/2026-12-21-add-marketing-center/review.md)覆盖活动发布、领取、同券争用、锁定、取消释放与支付核销 |
| 代码规范 | [控制语句大括号](openspec/changes/archive/2026-12-21-require-java-braces/review.md)和[重写标注](openspec/changes/archive/2026-12-21-require-java-override/review.md)均纳入自动检查，补齐 12 处 close() 注解，BUG-006 已关闭 |
| 持久层 | [5 个 Mapper](openspec/changes/archive/2026-12-21-adopt-mybatis-plus-mappers/review.md)映射 4 个实体，29 处 SQL 注解拆为 6 个通用操作和 23 条 XML 语句。User、Product、Inventory 隔离回归 19 + 12 + 14 项全部通过 |

### 晚间本地回归

通过 IDEA 构建并依次重启 UserApplication、ProductApplication 和 FluxCore Inventory JAR。订单预览超时后单独重启 FluxCore Order JAR。最终 18080～18088 的 9 个健康端点均为 UP，商城 5173 和后台 5174 首页均返回 200，标题正确。IDEA 构建提示 CatalogStore.java 使用的 JsonNode.fields() 已弃用。

- 通过本地 HTTP 和 OAuth 授权码 + PKCE 流程验证管理员、测试买家登录及本人信息，管理员保有订单、支付查询和营销读写权限。商城可见 2 款商品，商品详情、可售状态与后台余额查询成功。
- 直购 SKU 2 一件，应付 29,999 分。订单号 `FCE7F57EF9EF494CAA8736929F14A8CC32`，提交 TraceId `day4_e50363d00ad47653`，网关 102 ms 返回 202。订单到达 PENDING_PAYMENT / RESERVED 后主动取消，商城与后台均显示 CLOSED / RELEASED。库存总量 10，预占 0 → 1 → 0，可售 10 → 9 → 10。
- 本地保留合成买家、测试地址及一笔已关闭订单。额外 3 次只做预览，耗时 48、39、40 ms，库存未变。未触发支付，未操作真实资金。此次未重跑浏览器点击链路，未覆盖购物车下单。
- 默认全工程构建在 Mapper 改造时通过，97 项中 57 通过、40 跳过，不能与隔离测试重复累加。晚间采用 IDEA 构建和本地接口回归。

### 技术复盘

- 交易实验通过网关以 4 个客户端完成 142 单，64 笔支付、78 笔取消，其中 29 笔重复操作符合预期。提交到 202 的 P95 为 46 ms，从读地址到观察终态的 P95 为 1,888 ms。另取包含预跑、故障和浏览器操作的 248 单快照，逐单对账差异为 0。
- 营销服务层分别用 1,000 个买家竞争 100 份资格。秒杀和满减券最终各发 100 份，分别有 859、899 次返回待确认。名额守住了，待确认响应占比仍高，不能据此推算端到端吞吐。
- 首次 Mapper 隔离测试暴露临时账号可读员工审计表，改为仅允许写入该表后原断言通过。晚间健康检查通过时订单预览仍可能失败，应单独验证业务调用。

### 遗留问题及次日待办

- [x] P0 定位并修复 [BUG-007](doc/FluxCore-Bug防复发清单.md#bug-007--订单预览超时)。保留失败 TraceId `day4_290f268d4f1ab1b8`，12 月 22 日完成重打包、下游重启及两路预览回归，用户验收通过。长时间运行观察未覆盖。
- [ ] P1 联合评审 ES 商品搜索、本人订单搜索、后台订单检索及索引进度，定义权限范围、乱序防护、重建及降级。
- [ ] P2 评估营销待确认比例，补测营销死信、长时负载和四域对账。保留真机键盘、跨账号迟到响应及弃用 API 清理项。

## 2026-12-22 · Day 5 订单预览超时与九个服务的打包隔离

[技术学习笔记与 8 道面试题](doc/study/2026-12-22.md) · [复现实验](openspec/changes/archive/2026-12-22-fix-order-preview-timeout/design.md) · [验收记录](openspec/changes/archive/2026-12-22-fix-order-preview-timeout/review.md)

### 交付与验收

- [x] P0 关闭 BUG-007。应用普通包写入 `target/plain/`，九个可执行包及两个共享库保留原路径。Order 增加鉴权、请求体、地址及商品或购物车分段计时，网关超时不变。
- [x] 修复 `c52caa10` 和验收归档 `0991272e` 已推送到 `0.0.1-SNAPSHOT`。AC-701 至 AC-703 已同步至 [service-bootstrap](openspec/specs/service-bootstrap/spec.md)，归档后 16 份规格严格校验通过。
- [x] Maven verify 成功，57 项通过、40 项跳过。148 个 Java 文件的大括号和重写注解检查均无遗漏。

### 技术复盘

冷启动和仅重启下游均未复现。旧配置下运行中强制打包后，Order 的旧文件句柄只剩 96,435 字节，JVM 报类加载失败，直购和购物车预览均约 5 秒后返回 503。隔离实验确认九个应用的旧句柄均被改写。

修复后，九个旧句柄的内容摘要保持不变，九个新包均可启动。Order 进程号保持不变，直购耗时 262、48 ms，购物车耗时 70、57 ms，均返回 200，匿名请求返回 401。直购取消释放预留，购物车模拟支付扣减一件，测试 SKU 2 现货从 10 变为 9，预留归零。以上为本机接口回归，样本不足以估算尾延迟。

### 遗留问题及次日待办

- [ ] P1 先联合设计 Elasticsearch 搜索。Mall 覆盖商品和本人订单，Admin 覆盖订单检索与索引进度。一起评审页面、接口、归属过滤、乱序保护、重建切换和降级，确认后再实施。
- [ ] P2 补长时间运行下的订单预览观察，继续营销待确认比例、死信恢复和四域对账实验。保留真机键盘、跨账号迟到响应及弃用 API 清理项。

## 2026-12-23 · Day 6 搜索投影与秒杀高并发优化

**今日结论**　商品与订单搜索、秒杀领取优化均已验收归档。搜索维护后恢复原权限、读别名和服务。秒杀在本机 1,000 并发对照中，开启合并复核后三轮均无待确认，未发现超发或重复发放。

[技术学习笔记与 10 道面试题](doc/study/2026-12-23.md) · [搜索维护记录](openspec/changes/archive/2026-12-23-add-search-projections/review-v4.md) · [秒杀验证报告](openspec/changes/archive/2026-12-23-optimize-flash-claim-feedback/review.md) · [逐轮数据](openspec/changes/archive/2026-12-23-optimize-flash-claim-feedback/benchmark.csv)

### 交付与验收

- [x] 商城支持按品牌和类目名称筛选商品、搜索本人订单。管理后台支持订单检索和索引进度查询。BUG-008、009、010 均已关闭。搜索归档提交 `96e3dd48`。
- [x] 秒杀按活动和准入代次合并查询，逐人核对记录。商城区分已抢完、未查到记录、已受理和已发放，断连只重查结果。完成本机切版、开关启用及活动验收。实现 `a18e6f43`，归档 `efac6e37`。
- [x] 秒杀相关后端 27 项测试通过，无跳过。商城分别在营销入口开启和关闭时跑通同一组 47 项测试。两项变更归档后，OpenSpec 17 份主规格严格校验通过，在途变更为零。

### 技术复盘

**搜索**　复用同一员工令牌，撤权前、撤权后、恢复时，网关和直连的订单检索与索引进度均依次返回 200、403、200。停用 ES 后四个搜索相关接口返回 503，基础列表和详情仍可用。首次索引计数追平时消费组仍积压 7 和 2 条，暂缓切换。待积压清零、内容及版本校验通过后切至 v2 并回切 v1。恢复后核对 3 条商品和 7 条订单，无缺失、多余或差异。

**秒杀**　Redis 预扣完成时，MySQL 受理事务可能尚未提交。落选请求反复查库又与获准者竞争连接。合并复核后，同机每组 3,000 次首次请求中，待确认从 2,487 次降至 0，落选后 SQL 从 5,400 次降至 22 次，P95 三轮中位数从 358.7 ms 降至 296.8 ms。50 和 200 并发下 P95 略升。上述数据只覆盖服务层。另以浏览器验证丢包与 429 后只提交一次，短暂停用 Broker 期间两实例查到同一领取记录，恢复后成功发放。

### 遗留问题及次日待办

- [ ] P1 演练营销重试耗尽和死信恢复，核对恢复后的权益唯一性。
- [ ] P1 核对订单、库存、支付、营销四域在取消、超时和支付成功后的最终状态。
- [ ] P2 补充经网关与认证的持续压力测试，记录连接等待、慢 SQL、结果查询量和订单预览长时表现。真实切号与提交瞬间进程退出的组合故障仍待验证。
