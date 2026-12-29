## Why

Day 12 P1 来自昨日对账复测的遗留问题。12 次全局快照采样时排队均为零。今天的单笔验收确认了位点推进，但不能估计大量超龄领取与正常交易同时出现时的代价。

## What Changes

在隔离环境比较原调度、仅增加索引、索引加领取优先调度。分别测量稳定积压的只读核对成本、恢复时的排空速度及普通订单影响。输出可复现实验与启用建议。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- [marketing-grant-reconciliation](../../specs/marketing-grant-reconciliation/spec.md) 增加高积压验证与结果判定要求，原有运行语义不变。

## Impact

涉及 Marketing、Order、Inventory、Auth、User、Product、Gateway、Payment 的隔离测试和证据采集。无破坏性变更。不调整业务代码、API、界面、消息格式、日常库、服务开关或权限。生产容量与日常启用不在本次范围。
