## Why

P1 出现相同的 GrantBenefit 发送耗尽状态对应两种结果。Broker 暂停后已有一份权益，权限拒绝时仍在排队。仅统计 Outbox DEAD 会误导人工处置。

## What Changes

- Marketing 内按批自动核对异常发放事件，报告已发、未决、冲突和检查失败，另提供只读人工核对方法。
- 不自动重投、补发、退额或改写历史状态。不新增运维页面、跨库查询、基础设施或消息协议。
- 无破坏性变更。先在隔离环境启用，默认关闭。

## Capabilities

### New Capabilities

- `marketing-grant-reconciliation` 约束异常事件的只读核对、证据与告警。

### Modified Capabilities

无。保留营销领取与消息客户端身份约束。

## Impact

限定 Marketing 数据库与调度器，覆盖秒杀及优惠券的 GrantBenefit。其他服务和搜索不接入本版。
