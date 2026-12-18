# secure-web-access 设计确认记录

## 首次确认 · v3.2 · 2026-12-18

用户在明确询问是否批准 v3.2 进入 M2–M7 后回复“确认设计”。依据为提交 `a828a01bb7df847963d213f8ac5b0be91e4f52fd` 的 [四项决策和验收表](baseline-candidate.md)。其中待确认字样保留作历史依据。授权仅限本机独立库、两张表、虚构管理员、后台认证和人员管理开发及联调。不含修改系统信任、hosts、未知存量数据、商城或 main。

| 材料 | 原路径 | 确认内容同步后的快照 |
| --- | --- | --- |
| 提案 | proposal.md | baseline/v1/proposal.md |
| 14 个场景 | specs/admin-access/spec.md | baseline/v1/specs/admin-access/spec.md |
| 技术方案 | design.md | baseline/v1/design.md |
| 数据字典 | database-design.md | baseline/v1/database-design.md |
| 设计依据 | 仓库 doc 下的认证中心总体设计、User 数据库详细设计及 api 目录三份契约 | a828a01 |

v2 差异覆盖 AC-001–012 的本地 HTTPS、类型化主体、会话撤销、四类写操作、密码复核与审计。新增 AC-013、014 资料编辑与恢复。原文与适用附件可由上述提交还原。确认时尚无 SQL，后续 V1 须对照字段、权限及约束核验后执行。依赖兼容、密码性能、建表与并发、执行计划、证书及浏览器联调均待实测。
