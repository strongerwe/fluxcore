# 设计确认记录

## v1 · 2026-12-28

用户在 P1、P2 联合评审后回复「确认设计」。首次批准 AC-1501 至 AC-1508，本机按消费恢复、只读、指定管理员处置权分阶段启用。含相关重启、备份试恢复、V3 和最小授权。日常不提交恢复、不造数、不注入故障，不启用 V2。实际分配、权限、浏览器和回退验证见后续评审。

| 已确认材料 | 原路径 | Git 提交号或基线 |
| --- | --- | --- |
| 提案及三份增量 | proposal.md、specs/ | baseline/v1/ 同路径 |
| 联合设计及附件 | design.md、frontend-design.md、database-design.md | baseline/v1/ 同路径 |
| 契约 | doc/api/marketing-messages-admin.openapi.yaml | 84290941 |
| 迁移 | fluxcore-marketing/src/main/resources/db/migration/V3__grant_decision.sql | 84290941 |
