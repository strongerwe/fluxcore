## Why

Day 3 承接[路线图](../../../../ROADMAP.md)第 2 周。商城已有[本人查询](../../../../doc/api/mall.md)，个人中心尚无收货地址。下单前需要维护可隔离、可选择的地址簿。

## What Changes

- 登录消费者可维护本人地址、设置唯一默认项，竞争写入不会丢失更新。
- 不开放后台代改、地理编码、跨境配送或订单快照。不改变已有本人响应。
- 仅增表与可选路由，开关默认关，无破坏性变更。

## Capabilities

### New Capabilities

- mall-addresses：消费者地址簿、访问隔离与默认地址一致性。

### Modified Capabilities

无。沿用商城身份校验。

## Impact

Gateway、User、Mall 和本地启动说明。复用 User 数据库，不引入服务、事件或新依赖。
