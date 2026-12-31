## Why

[售后验收](../archive/2026-12-31-add-order-after-sales/review.md)中曾出现普通队列积压为零、退款命令却进入死信的样本。现有运维中心只处理营销发件。员工需要判断钱是否已退、库存是否已回补，以及哪一步允许安全恢复。

## What Changes

- 在 Admin 运维中心增加售后异常消息、业务一致性核查、人工处置记录。保留原营销入口。
- Order 按案件汇集本域及 Payment、Inventory 只读证据。区分发件、消费、死信与业务流水。首版仅允许符合条件的 Order 发送耗尽命令重启一次原事件发送周期。
- 仅在隔离环境验证。日常写入、死信补投、批量恢复、直接改账、营销恢复策略调整和性能压测不在范围。

## Capabilities

### New Capabilities

- [after-sales-operations](specs/after-sales-operations/spec.md) 售后消息核查、恢复与审计。

### Modified Capabilities

- [admin-access](specs/admin-access/spec.md) 运维读写分权。
- [web-applications](specs/web-applications/spec.md) 后台入口、操作与恢复反馈。
- [simulated-payment](specs/simulated-payment/spec.md) 按案提供模拟退款证据。
- [inventory-management](specs/inventory-management/spec.md) 按案提供回补证据。

## Impact

影响 Admin、Gateway、User、Order、Payment、Inventory。Order 增加审计表和查询索引，沿用 MySQL 和 RocketMQ。Mall、Auth、营销旧功能仅回归。详见[联合设计](design.md)。
