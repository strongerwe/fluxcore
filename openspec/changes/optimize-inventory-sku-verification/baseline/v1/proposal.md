## Why

[Day 12 待办](../../../Daily-Work-Report.md)及 [BUG-015 诊断](../diagnose-checkout-under-grant-backlog/review.md)记录了七次库存回查超时。完整详情做了两次查询及规格反序列化，但现有证据无法把全部延迟归因于此。

## What Changes

在独立副本上分阶段计时，对照完整详情与单条 SKU 资格查询，验证失败关闭、订单唯一性及消息核账。保持 500 ms、实时核价与库存复核。无破坏性变更，不上线、不改变日常开关、不续跑中止轮。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- [inventory-management](../../specs/inventory-management/spec.md) 增加公开库存回查等价性、故障及性能验证要求。

## Impact

仅隔离副本 Product、Inventory、诊断驱动和脱敏报告。Order、Gateway、购物车和双端为回归边界。无生产接口、数据库结构或依赖变更。是否推广由评审证据决定。
