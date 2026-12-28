# 设计确认记录

## v1 · 2026-12-28

- bound-grant-consumer-recovery 来自 BUG-013。研发在展示 v1 后回复「确认」。
- 首版覆盖 AC-1301 至 AC-1304，确认隔离 Marketing 子进程参数对照、四组验证和 30 / 60 / 180 秒门槛。无业务接口、页面或数据库变更，不授权日常切换。
- 持续故障、同 JVM 订单权益通道、回退风险待验证。

| 已确认材料 | 原路径 | 基线快照路径 |
| --- | --- | --- |
| 提案 | proposal.md | baseline/v1/proposal.md |
| 规格 | specs/rocketmq-client-identity/spec.md | baseline/v1/specs/rocketmq-client-identity/spec.md |
| 设计 | design.md | baseline/v1/design.md |
