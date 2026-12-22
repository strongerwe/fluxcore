# BUG-007 v1 修复评审 · 2026-12-22

## AC-701 运行中的可执行包

- 根 POM 将 maven-jar-plugin 普通包放入 target/plain。Common、Reliable Message Starter 显式沿用 target。Boot 的 repackage 版本、输出位置和 IDEA 配置未变。
- 在 macOS 运行 `python3 scripts/check-repackage.py`。旧版九个打开的 JAR 全部摘要变化。修复后强制执行第二轮 package，九个原句柄 SHA-256 均保持不变，新包结构和两份共享库正确。
- `python3 scripts/check-services.py` 逐个启动九个可执行包，均为 200 UP。端口冲突被拒绝，原网关仍可用。

## AC-702 预览和拒绝路径

IDEA 启动九个本机服务，首次试算前执行 `mvn -o -DskipTests -Dmaven.jar.forceCreation=true package`。Order 进程号保持 31705。九个健康端点均 UP。旧版复现见 [设计记录](design.md)，本轮经网关各两次，金额均为 29999 分。匿名请求 401。

| 来源 | TraceId | HTTP | 客户端 ms | 网关 ms | 鉴权 µs | 读入 µs | 地址 µs | 商品或购物车 µs |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 直购 | b7_1f8fe17936b9 | 200 | 262 | 258 | 112147 | 583 | 9854 | 8818 |
| 购物车 | b7_bad0f10e80ab | 200 | 70 | 66 | 9380 | 97 | 9091 | 21341 |
| 直购 | b7_48fc0b9fa590 | 200 | 48 | 45 | 9879 | 79 | 9781 | 7106 |
| 购物车 | b7_5c5065802249 | 200 | 57 | 54 | 7910 | 87 | 7120 | 17223 |

OrderController 与 Checkout 通过 finally 记录单调时钟耗时。新增日志只含 TraceId、固定阶段和耗时，无令牌、地址内容或请求体。保留原异常和超时，不改接口和表结构。

## AC-703 真实本地交易

通过本机网关测试账户、MySQL 和 RocketMQ 复核订单与库存。两笔下单均为 202，进入 PENDING_PAYMENT 时预留一件。

- 直购取消 b7_266b0e34aa8c，订单 CLOSED，预留 RELEASED，现货 10，预留 0。
- 购物车模拟支付 b7_0aff60569454，订单 PAID，预留 CONFIRMED，SKU 2 现货 9，预留 0。保留两笔测试订单，无外部扣款。

## 工程检查与限制

- JDK 25，`mvn -o verify` 成功。97 项中 57 通过、40 跳过，失败和错误均为 0。未执行全部依赖专用环境的测试。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt` 和 `java scripts/CheckJavaOverrides.java` 通过。148 个 Java 文件均无遗漏。
- `openspec validate --all --strict` 17 项通过。无页面或 Mapper 修改。仅验证 macOS 顺序构建与本地接口，不覆盖并发构建、Windows 或浏览器操作。
- 回滚时停服，再还原三个 POM 和两个 Java 文件，重新构建并从 IDEA 启动。测试订单保留。开发验证完成。

## 验收与归档 · 2026-12-22

用户明确验收通过，BUG-007 关闭。修复提交为 c52caa10。AC-701 至 AC-703 已同步至 [服务启动规格](../../../specs/service-bootstrap/spec.md)。本次未做长时间运行观察。
