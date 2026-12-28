# 预览认证链路 v1 验证记录

[确认基线](design-confirmation.md) · [实施任务](tasks.md) · [性能记录](../../../../doc/experiments/2026-12-27/checkout-auth.md) · [回退步骤](../../../../doc/local-infrastructure.md#预览认证实验开关)

## 范围和代码评审

- P11～14　AuthSecurity 按域构造独立 MachineSecretEncoder。配置哈希、域、进程内随机密钥绑定不可变实例。替换实例后旧请求只能向旧实例发布。锁内决定是否复核，锁外同步执行 BCrypt。提前复核失败清除旧记录。时间从完整成功开始计算，命中不续期。指纹不同不能使用他人的在途结果。只有内省机器身份走该分支，口令登录、令牌与实时权限不缓存。
- P15～16　Checkout.previewIdentity 保留单一授权头、AdminTokens 的 MALL 验签和 requireScope。两端均按同一 Domain.MALL 前缀解析同一个已验证主体。Order 只把原始 Bearer 和 TraceId 传给既有回环 User 地址，不接受客户端指定下游，不跟随重定向。MallAuthentication 每次内省并用主体、session_version 查有效账号。AddressController 从该账号取 owner，单条查询读取地址簿。合并模式先确认版本及列表结构，才进入 OrderController 的参数解析、购物车版本检查和预览落库。未匹配本人地址或版本返回 409。
- P17　订单提交仍由 OrderStore.submit 重新读取报价、比较快照并执行 verifyActor。报价与授权未变成跨服务事务。读取后才发生的改址或注销可能与在途预览并发，下一次预览或提交必须重新核对。合并模式会对已通过认证的畸形请求提前读一次地址，不增加重试。
- P18　隔离构建在独立目录进行，回环 19080～19088 对应 Gateway 至 Cart，Auth 监听 IPv6 回环。每轮使用新 MySQL 8.4、Redis、RocketMQ，日常 JAR、数据库、开关和权限名单不变。未调整对账任务、连接池、令牌期限或重试策略。

## 功能验证

|场景|结果及证据|
|---|---|
|P11～12|MachineSecretEncoderTest 使用可控时钟和阻塞替身，44.999 秒无复核，45 和 59.999 秒各 32 个命中可直接通过。60 秒时等待超时或中断均拒绝，中断标志保留。成功后重新计时，空闲 61 秒需完整校验。|
|P13～14|错误指纹、替换实例、完整验证失败和异常、原模式回归通过。AuthFlowTest 在随机端口用复核异常替身验证 Spring 实际内省端点返回 503 temporarily_unavailable。MallContextTest 覆盖两域隔离。真实双开时 admin 与 mall 各自出现 cold。|
|P15|隔离双开和重建双关分别使用真实 OAuth 登录。DIRECT、CART 不带券均为 22,900 分，带券均为 19,900 分，两模式响应字段集合一致。按 TraceId 统计直购调用次数见性能记录。|
|P16|两模式均拒绝员工令牌 401、他人地址及旧地址版本 409 ADDRESS_CHANGED、注入 customerId 400。注销、提升会话版本、停用均为 401。停隔离 Auth 后为 503 DEPENDENCY_UNAVAILABLE。以上每项比对预览行数不变。CheckoutTest 另验证重复头、损坏地址、依赖失败时未访问 OrderStore。|
|P17|两模式均在预览后改地址版本再提交得到 409，注销再提交得到 401。重复提交返回同一单号。后台授权查单成功，员工登出后 401。取消首单、购物车带券模拟支付第二单，每模式 8 条不同预览、2 张订单、1 笔 19,900 分支付流水。OrderTransactionTest 另用真实临时 MySQL 和远程替身验证改址、撤权拒绝后无写单及恢复后幂等。|

BUG-007 按隔离打包、冷启动首次业务请求和回退重建检查。BUG-009 用停止 Auth 的实际依赖故障检查。BUG-011 压测对不确定响应只查反馈，未重新注入提交结果未知。BUG-012 每轮独立进程、独立统计，不复用消费者或混算实例结果。功能验证通过服务 API 完成，未操作浏览器页面。轮换使用两个独立编码器实例验证，未执行线上密钥轮换。

## 命令和环境

- JDK 25.0.2、Maven 3.9.9。独立副本运行 `mvn -o -q -pl fluxcore-order,fluxcore-auth -am package -DskipTests`。根目录运行 `mvn -q -o -pl fluxcore-auth,fluxcore-order,fluxcore-user -am test`。
- 随机端口测试指定 FLUXCORE_AUTH_SETTINGS 和 FLUXCORE_MALL_TEST，运行 `mvn -o -q -pl fluxcore-auth -am -Dtest=AuthFlowTest#unavailableMachineReviewReturns503,MallContextTest -Dsurefire.failIfNoSpecifiedTests=false test`。关闭测试服务器时出现 Tomcat AsynchronousCloseException，测试断言通过。
- 临时库设置 FLUXCORE_ORDER_TEST=isolated 和对应 FLUXCORE_ORDER_SETTINGS 后执行 `mvn -q -o -pl fluxcore-order -am test`，OrderTransactionTest 3/3 通过。上述为分批测试，未运行依赖日常员工账号的整套集成测试。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt` 和 `java scripts/CheckJavaOverrides.java` 通过，169 个文件均无遗漏。
- `openspec validate --all --strict` 和 `git diff --check` 通过。双开与双关各 8 条落库预览，分别含 5 条直购、3 条购物车。按 Order 分段逐条核对，双开均为一次 addresses、零次 me，双关均为一次 addresses、一次 me。
- 12 个完整轮次达到三轮中位数目标，异常及发放统计上下界详见性能记录。隔离容器和服务均已停止，19080～19088 无监听。日常 6 个容器仍运行，18080～18089 健康接口和 5173、5174 首页均为 HTTP 200。等待用户验收，不启用、不归档。增强对账 A/B/C 仍待单独复测。

## 2026-12-28 · 本机验收完成

用户在本机验收后明确回复“验收完成”。本次验收范围为订单预览认证优化。启动时核对 Auth 提前复核、Order 合并地址读取均开启，10 个后端健康检查通过，两个前端首页可访问，9 个 RocketMQ 消费组无积压。

验收前通过商城接口核对直购和购物车两条路径，各自不带券 69.99 元，使用满 40 减 5 元券后 64.99 元。四次预览均成功，权益保持可用、商品有货。准备阶段未代用户提交订单。营销增强对账的三组性能复测仍独立开放。
