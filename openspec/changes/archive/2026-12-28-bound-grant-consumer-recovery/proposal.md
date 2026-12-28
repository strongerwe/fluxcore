## Why

[BUG-013](../../../../doc/experiments/2026-12-28/grant-restart.md) 中 RocketMQ Broker 暂停后缩容，仍有已退出进程占用消费队列。原有 AC-1203 仅校验最终清空，未检查恢复时间与已失效连接。需要避免把进程启动成功误判为消费恢复，也要避免操作人员据此重复发送已进入 Broker 的事件。

## What Changes

- 以营销发放组为试点，区分应用存活、消费组成员、实际队列归属及业务完成。覆盖正常缩容、暂停后立即换实例、等待旧连接消失及网络故障恢复。
- 定义有上限的恢复验证和停止条件，评估仅在隔离 Marketing 进程调整超时连接处理的收益及副作用。验证失败保留原配置。
- 不改业务状态机、主题、消费组、身份规则、权限、投递次数或位点，不放开 SENT 人工重投。不改动日常实例或共享 Broker。本次无破坏性接口变化或数据迁移。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `rocketmq-client-identity` 在既有独立身份、同组重启约束之上，增加异常恢复期间的成员及队列验证。

## Impact

Marketing JVM 内的发放、订单权益通道及隔离验证工具。保留 Starter 默认行为。Admin、Mall、Auth 托管页和 P2 人工处置保持原边界。候选策略及验收阈值统一见设计，待确认。
