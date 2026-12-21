## Why

[路线图](../../../../ROADMAP.md)明确需要独立购物车。[HomeView](../../../../fluxcore-mall/src/views/HomeView.vue)只有静态购物车提示，真实商品模式缺入口。需要让消费者保留购物意向并可核实数量。

## What Changes

- 登录后按 SKU 加购、改量、勾选和移除。防止重复加购，区分商品下架和依赖故障。
- 不做匿名车合并、批量清空、库存占用、成交价锁定、下单或营销。
- 默认关闭业务路由，第九个 Java 应用可独立启动。新增模块与独立库，无既有 API 破坏性变更。

## Capabilities

### New Capabilities

- shopping-cart：按消费者隔离的购物意向及当前商品展示。

### Modified Capabilities

无。新增应用遵守独立启动及依赖规范。

## Impact

Cart、根 POM、启动检查、Gateway、Mall。复用 User 本人接口和 Product 公开查询。MySQL 持久化，Redis 加速留待性能证据。无新增交易事件。
