## Why

12 月 28 日隔离演练已验证消费恢复参数和异常消息处置。日常 Admin 5174 的入口仍关闭，营销库缺少处置表，6174 的验收结果不能直接证明日常环境可用。需要让日常 Marketing 在网络恢复后及时消费，并允许指定管理员安全核对发件情况。

## What Changes

- P1 仅在本机 Marketing 启动项启用已验证的连接参数，核验两条消费链路并保留独立回退路径。
- P2 在日常库核验迁移前置条件，先向 local_admin 开放只读入口，通过后再开放单事件处置权限。真实处置另行授权。
- 记录两个环境的识别方法和分阶段停止条件。保留原接口、消息协议、消费组、默认关闭策略和其他中心。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- [rocketmq-client-identity](../../../specs/rocketmq-client-identity/spec.md) 增加日常进程启用与回退检查。
- [marketing-message-intervention](../../../specs/marketing-message-intervention/spec.md) 增加日常迁移与分级开放条件。
- [web-applications](../../../specs/web-applications/spec.md) 增加日常入口和隔离验收区分要求。

## Impact

涉及本机 IDEA 启动项、Admin 环境、User、Gateway、Marketing、fluxcore_marketing 和验证记录。无破坏性契约变更，不改 Starter、Broker、Mall、Auth 或其他环境，不执行日常故障注入、数据补写或消费位点重置。
