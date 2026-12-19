# 设计确认记录

## v1 · 2026-12-19

Day 2 P1 add-inventory-management。用户在 v1 联合评审后明确回复“确认设计”，批准 AC-001 至 AC-012。首版涵盖单仓独立库、双端接口和页面、本地命令与 Outbox 原子验证。真实消息投递与交易编排留给交易阶段。尚无迁移脚本，数据库约束、并发、授权和前端均待实测。

原路径以 openspec/changes/add-inventory-management/ 为根，按仓库相对路径保存至 [v1 快照](baseline/v1/openspec/changes/add-inventory-management/)，逐文件见 [SHA256SUMS](baseline/v1/SHA256SUMS)。

| 确认材料 | 原目录下的相对路径 |
| --- | --- |
| 需求及规格 | proposal.md、specs/inventory-management/spec.md、specs/admin-access/spec.md |
| 设计与页面 | design.md、frontend-design.md |
| 契约 | admin.openapi.yaml、mall.openapi.yaml |
| 数据库 | database-design.md |
