# 设计确认记录

## v1 · 2026-12-26

Day 9 P0.1 prioritize-queued-grant-reconciliation 首版，覆盖 AC-R23～28。用户明确回复“确认设计，按 v1 实施并验证”。批准领取优先、全局快照、单索引及三组隔离对照。未授权日常库迁移或开关切换。待验证线上查询成本、时效、故障恢复和业务延迟。无前端或接口变动。

|已确认材料|原路径|快照|
|---|---|---|
|提案|proposal.md|baseline/v1/proposal.md|
|规格|specs/marketing-grant-reconciliation/spec.md|baseline/v1/specs/marketing-grant-reconciliation/spec.md|
|设计|design.md|baseline/v1/design.md|
|数据库|database-design.md|baseline/v1/database-design.md|
|已有结构|fluxcore-marketing/src/main/resources/db/migration/V1__marketing.sql|bbd6e7d8，V2 待实现|
