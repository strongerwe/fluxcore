## Why

[BUG-014](../../../doc/FluxCore-Bug防复发清单.md) 来自 P2 的两张验收截图。恢复已受理，页面仍展示提交前的耗尽状态和空历史，操作员容易误判失败。手动复查后已发放，详见[原验收记录](../archive/2026-12-28-design-marketing-message-intervention/review.md)。

## What Changes

- Admin 收到匹配回执后区分操作决定与业务结果，标识旧数据，有限刷新同一事件详情及处置记录。查证失败允许手动复查。
- 不自动重发恢复命令，不改变发放、重试、权限和环境开关。兼容既有接口，无破坏性变更或迁移。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- [web-applications](../../specs/web-applications/spec.md) 在 AC-M03、M04 上补充受理到终态之间的展示、刷新上限和迟到响应隔离。

## Impact

只涉及 Admin 异常消息详情和回归验证。复用 Marketing 查询与原回执，新增有限只读请求。Mall、Auth、数据库、消息协议及日常部署不变。
