## Why

Day 8 P1 中，144 笔已受理秒杀有 141 笔首次立即核对仍在排队。客户端随后等待约一秒，导致获发后不能及时看到资格。提交未知的买家仍需要立即核对本人记录。

## What Changes

- 仅对本次主动提交、明确新受理且排队的秒杀，调整结果页首次自动核对时机。增加默认关闭的 Mall 本地开关。
- 沿用现有接口、本人归属、有限轮询、手动核对及购买入口，不自动重提，不改优惠券。
- 无破坏性变更。关闭开关恢复原节奏。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `marketing-claims` 增加首次查询条件、失效保护及负载对照。

## Impact

涉及 Mall 会话请求适配与活动结果页。Admin、Auth、Gateway 和 Marketing 仅回归。无迁移和新依赖。
