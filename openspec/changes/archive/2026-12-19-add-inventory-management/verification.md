# 库存中心 v1 验证

2026-12-19，JDK 25.0.2、Maven 3.9.9。单独的回环 MySQL 8.4.13 容器执行 V1__inventory.sql 建立 7 表。设置 FLUXCORE_ISOLATED_INVENTORY=true，FLUXCORE_INVENTORY_SETTINGS 仅指向隔离实例的私有配置，执行 mvn -o -pl fluxcore-inventory -am test。首次时间函数被注释模板替换导致语法错误，修复生产 SQL 与测试夹具后 6/6 事务用例通过，共享模块 4/4。覆盖 AC-001 至 007 的事务部分，含 100 单争 1 件仅 1 单成功、终态竞争、Outbox 唯一键故障回滚。故障夹具在隔离库留下独立 DEAD 事件，不可用于发布。

## 联调记录

- IDEA 控制台启动 Auth、User、Product、Inventory、Gateway 和双端。隔离商品库、库存库联调使用真实管理员和消费者令牌。经 18080 和直连 18084，后台缺凭据、消费者访问后台、员工访问商城均 401。匿名查询不可见规格 404。员工权限读写分离、锁后复核失败和本人不匹配另用模拟身份响应测试，避免改动日常员工权限。
- 隔离库中创建两款随行音箱。未发布 404，上架后 UNAVAILABLE，错误归属 404。建账 10 件、同号回放与本人查询返回相同回执，异参及换号重复建账 409。减少 10 件再补回 10 件，商城依次返回 IN_STOCK、SOLD_OUT、IN_STOCK。流水共 3 条。浏览器另验证库存提交后拦截成功响应，重新加载并核对原回执成功。后续日常库只读抽查 3 款公开商品，库存 0 行，未建账商品详情显示暂不可售。
- 事务验证另覆盖建账 10、预占 4、减少 6、释放后可用 4。隔离库对账查询余额预占与有效明细汇总、版本与流水总数、两种空回执，差异均 0。业务命令未提供外部入口，未从浏览器发订单命令。
- Node 24.22.3、pnpm 11.25.0，沿用已有锁文件及依赖。两端运行 pnpm lint、format:check、typecheck、test:unit、build，构建打开商品、库存及对应身份开关。Admin 首轮格式未通过，重新格式化后全通过，50 项单测。Mall 34 项通过。Chrome 真实回环站点，375、720、721、1440 像素验证布局，放弃弹窗与数量单位发现的问题见复审。商城方向键切换、延迟旧响应、网络中断与手动重试通过。日常库只读回归 node scripts/check-inventory-ui.cjs 3 通过。node scripts/check-mall-search.cjs 六种宽度共 24 个场景通过。
- 单独的执行计划库模拟 1 万 SKU、10 万流水。EXPLAIN ANALYZE 普通 SKU 最初走唯一键后排序 10 行，追加热点样本后单款达 1 万行，首页优化器选用 PRIMARY 逆序过滤。指定 ix_history 后两款都走联合索引逆序范围，实际返回 10 和 21 行。仅验证访问路径，不作为生产耗时承诺。
- 复跑商品集成测试时复用上轮库导致固定编码重复，已改用全新临时容器。商品测试必须从空 catalog_service_test 开始；库存事务测试仅允许 inventory_service_test。两个库分别执行对应 V1 脚本，FLUXCORE_PRODUCT_TEST=isolated 并单独指定两个服务的测试连接。禁止对日常库运行。
- 最终执行 `mvn -o -pl fluxcore-inventory,fluxcore-user,fluxcore-product,fluxcore-gateway -am verify` 成功。63 项中 57 项通过、6 项 User 条件用例未启用（StaffTransactionTest、LocalStaffTest、UserLoopbackTest、CustomerDirectoryTest），无失败。Inventory 14 项全部通过，包括隔离 MySQL 9 项和跨 SKU 分页，Product 12 项通过。OpenSpec 全量严格校验 10 项通过，确认版快照 8 份一致。
