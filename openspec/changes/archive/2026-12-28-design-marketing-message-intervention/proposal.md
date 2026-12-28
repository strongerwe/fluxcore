## Why

[Day 10 的 P2](../../../../Daily-Work-Report.md)要求定义异常消息人工处置的授权、幂等和审计。[现行只读核对](../../../specs/marketing-grant-reconciliation/spec.md)区分发件耗尽与业务结果。发送超时后仍可能迟到消费，直接重投可能掩盖冲突。运营人员需要按证据判断，并能追查谁批准了哪一次恢复。

## What Changes

- Admin 增加运维中心，按营销 GrantBenefit 发件查询证据、阻止原因和处置历史。查询和操作分别授权。
- 提请评审的写入范围为单笔 DEAD 原事件一次人工恢复机会，默认关闭。每次决策可追溯，受理与最终发放分别显示。
- 排除 RocketMQ 消费死信拉取、SENT 重发、缺失事件重建、批量操作、补发权益、名额调整及其他业务域。核对器继续只读。
- 兼容增量，先迁移营销审计表，再部署关闭开关的应用。无事件格式和 Mall 契约变更。

## Capabilities

### New Capabilities

- `marketing-message-intervention` 管理后台异常发件查询、受控恢复和审计。

### Modified Capabilities

- `admin-access` 新增营销消息独立权限。
- `web-applications` 追加运维中心入口与撤权回收行为。

## Impact

涉及 fluxcore-admin、User、Gateway、Marketing 与公共营销路由和鉴权。沿用 Auth、MySQL、ReliableChannel 和现有消费者。验收仅在隔离库与专用 MQ 中进行，日常授权、迁移、开关及真实重投均另行决定。
