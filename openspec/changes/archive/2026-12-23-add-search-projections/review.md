# Day 6 搜索投影实施检查

2026-12-23，v1 已确认，本机阶段验证通过，完整验收待办。原设计状态由 [确认记录](design-confirmation.md) 更新。未归档。

## 证据

| 范围 | 本次结果 | 待补 |
| --- | --- | --- |
| AC-601 | 本机商城搜索“小米”“环”“小米手环”，浏览器从全部商品进入，价格升序及基础查询恢复 | 商品筛选当前按类目与品牌编号输入。补充上下架、停用最低价 SKU、多页及组合筛选 |
| AC-602 | 买家只见本人数据，搜索其他买家单号为空，小写本人完整单号可查。伪造 ownerId 和超限 size 返回 400 | 多页及会话切换压力 |
| AC-603 | 员工可查订单及进度，跨端和匿名请求被拒。浏览器模拟 403 后原列表、详情及进度消失 | 实际撤销员工授权后复测网关和直连 |
| AC-604 | 商品审计回滚事务中新增事件 1，回滚后净增 0。测试订单创建、取消后能按手环及 CLOSED 检索，预占已释放。ProjectionWriterTest 模拟重复、旧版本、同版本冲突和双写局部失败 | 真实死信耗尽与恢复。投影 traceId 目前取事件号 |
| AC-605 | audit.py 实测商品 3、订单 7，缺失、多余、差异均为 0。9 个消费组各 1 实例，积压 0。切换脚本 3 项模拟测试通过 | 并发重建和真实切回，未冻结业务，未改动现有别名 |
| AC-606、607 | Chrome 375 和 1440 宽度检查。Mall 全部商品、我的订单，Admin 工作台交易中心、手机后台导航进入订单查询。Enter、Esc、详情、模拟 503 及恢复通过 | 未中断 ES，未测真实断连耗时及慢响应交错 |

## 验证命令

- `mvn -o verify` 统计 100 项，执行 60 项，失败和错误 0，跳过 40 项。未将跳过的环境测试视作通过。未新增或更改 Mapper。
- `java scripts/CheckJavaBraces.java`、`mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaOverrides.java` 通过，156 个文件两项扫描均无违规。
- `python3 scripts/check-repackage.py` 保持 10 个已打开的启动包不变和 2 个类库可用。`python3 scripts/check-services.py` 临时端口 10 个 UP，冲突拒绝后网关仍健康。
- Node 24.22.3，pnpm 11.25.0。两端独立执行 lint、format:check、typecheck、test:unit、build，Admin 59 项，Mall 44 项通过。浏览器脚本 `node scripts/check-search-ui.cjs` 需本机 Playwright、Chrome、含手环订单的 FLUXCORE_SEARCH_BUYER 回归账号，以及 FLUXCORE_TEST_ADMIN_PASSWORD_FILE、FLUXCORE_TEST_BUYER_PASSWORD_FILE 指向私有文件。
- `docker compose config -q` 和 `python3 -m unittest discover -s scripts/search` 通过。迁移依赖、对账限制、重建和开关回退见 [本地手册](../../../../doc/local-infrastructure.md#day-6-本地搜索)。尚未进行十万事件规模的执行计划测试。
