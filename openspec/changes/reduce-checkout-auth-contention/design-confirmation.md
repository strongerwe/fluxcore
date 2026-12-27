# v1 设计确认 · 2026-12-27

Day 10 P0，用户明确回复“确认设计，按 v1 实施并验证”。首次确认 AC-P11～P18。批准 45 秒提前复核、60 秒硬截止、最长等待 500 ms，以及仅在预览复用同令牌的本人地址授权、隔离环境四组验证。日常开关不变。无前端、外部 API、数据库脚本变动。

可还原基线为 Git 提交 `f31deb471226527135ac98f5c629cb4da6206859` 的 `openspec/changes/reduce-checkout-auth-contention/` 目录下 proposal.md、design.md、specs/admin-access/spec.md 和 specs/order-checkout/spec.md。待验证低流量跨截止、异常映射、归属与负载收益。营销对账验收独立保留。
