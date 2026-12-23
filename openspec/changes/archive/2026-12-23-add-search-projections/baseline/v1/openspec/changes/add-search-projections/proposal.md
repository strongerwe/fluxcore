## Why

Day 6 P1 来自 ROADMAP 第 5 周。Mall 商品按名称查询，本人订单可翻页，Admin 订单按完整订单号查询。运营需要按时间和状态定位订单，买家需要按商品名查历史订单，索引延迟时仍须保证归属和交易正确。

## What Changes

- 增加商品全文搜索、本人订单搜索、后台订单检索及投影进度。现有详情和基础查询继续可用。
- 通过两个业务域的事务发件箱和 RocketMQ 更新 ES。覆盖重复、乱序、重建、回退和异常场景。
- 不引入付费服务、中文插件、跨库读取、人工重放页面或交易写入口。无破坏性 API 变更，需先执行两个增量迁移。

## Capabilities

### New Capabilities

- search-projections 管理双端搜索、索引更新、访问范围与恢复。

### Modified Capabilities

无。原商品及订单接口和授权语义保持不变。

## Impact

建议新增仅消费消息的 fluxcore-search 应用。Product、Order 持有源数据并继续提供各自的查询接口。影响 Gateway 白名单、两端页面、MySQL 本域迁移、MQ 权限及 ES 映射。仅申请设计评审。
