# 设计确认记录

## v1 · 2026-12-29

用户对 BUG-015 诊断设计明确回复「确认设计」。首次批准 AC-1701 至 1705。仅限隔离副本观测、异常核账演练和最多八轮，保留停止条件。未批准修改业务行为、恢复九轮或切换日常服务。故障归因与终态待验证。

| 已确认材料 | 原路径 | 基线 |
| --- | --- | --- |
| 需求、设计和数据库设计 | proposal.md、design.md、database-design.md | baseline/v1/ 同名文件 |
| 规格 | specs/order-checkout/spec.md | baseline/v1/specs/order-checkout/spec.md |
| 既有服务与脚本 | fluxcore-*/src/main | 3dd73060，无新迁移、页面或 API |
