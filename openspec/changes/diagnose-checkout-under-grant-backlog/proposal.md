## Why

[BUG-015 的两轮千条实验](../verify-grant-backlog-recovery/review.md)中，库存回查商品的最大耗时分别为 42 ms 与 563 ms，后者伴随下单 503。主机高负载和采样任务重叠都是候选原因，现有证据无法将两者分开。上次失败后临时库退出，还缺少该次提交的最终核账记录。

## What Changes

在独立环境交叉控制到期积压量和 MQ 采样并发，区分订单、库存客户端与商品服务各段等待。先演练异常中止时的只读核账，再做对照。交付可复查的时间线、归因边界和修复建议。保留未复现或证据不足的结论。

不调整 500 ms 等待上限，不省略 SKU 校验，不改日常开关，不修复业务实现，不恢复原九轮。无破坏性变更，无迁移。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- [order-checkout](../../specs/order-checkout/spec.md) 增加并发下单故障诊断和中止核账验证要求。保持报价复核、服务端授权和按预览查询的契约。

## Impact

使用 Gateway、Auth、User、Cart、Order、Product、Inventory、Marketing 和 Payment 的隔离副本，复用本机 MySQL、Redis、RocketMQ 镜像。仅涉及实验工具、隔离观测与报告。无新基础设施、接口、事件、页面或持久化结构。
