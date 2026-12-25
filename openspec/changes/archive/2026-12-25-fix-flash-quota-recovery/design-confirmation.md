# 设计确认记录

## v1 · 2026-12-24

用户在 BUG-011 联合评审后回复“确认设计”。首次批准 AC-901～906、秒杀最后 30 秒的有条件提前检查、5 秒预扣保护、行锁与代次隔离、默认关闭的独立开关和双端兼容方案。10 秒是健康单名额样本的验证目标，极短窗口、持续锁争用和大活动仍有恢复风险。实现、测试及人工验收待完成。

| 已确认材料 | 原路径 | 确认版 |
| --- | --- | --- |
| 提案 | proposal.md | [快照](baseline/v1/proposal.md) |
| 增量规格 | specs/marketing-claims/spec.md | [快照](baseline/v1/specs/marketing-claims/spec.md) |
| 设计 | design.md | [快照](baseline/v1/design.md) |
| 双端设计 | frontend-design.md | [快照](baseline/v1/frontend-design.md) |
| 既有接口 | openspec/changes/archive/2026-12-21-add-marketing-center/{admin,mall}.openapi.yaml 和 openspec/changes/archive/2026-12-23-optimize-flash-claim-feedback/mall.openapi.yaml | 4eb2c1de，无更改 |
| 数据库 | fluxcore-marketing/src/main/resources/db/migration | 4eb2c1de，无迁移 |
