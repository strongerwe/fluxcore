# initialize-web-apps 设计确认记录

## v1 · 2026-12-18

用户在收到双前端规划、初始化提案及设计链接后回复「确认」。此为首次确认，覆盖当前变更 AC-001 至 AC-005，无前版差异。设计标题中的“待评审”保留为送审时原文，当前状态以本记录为准。

| 材料 | 原文 | 确认版 |
| --- | --- | --- |
| 变更范围 | [提案](proposal.md) | [v1](baseline/v1/proposal.md) |
| Maven 聚合边界 AC-001 | [工程结构](specs/project-structure/spec.md) | [v1](baseline/v1/specs/project-structure/spec.md) |
| 前端工程 AC-002 至 AC-005 | [双端规格](specs/web-applications/spec.md) | [v1](baseline/v1/specs/web-applications/spec.md) |
| 工程设计 | [设计](design.md) | [v1](baseline/v1/design.md) |

两端分别管理 pnpm 依赖和锁文件，独立于 Maven。商城使用 5173，后台使用 5174。首版包括基础布局、路由、请求边界和模拟异常验证。实际认证、后端授权、交易页面、购物车服务与部署另行评审。无数据库设计和 SQL 变更。

四份文件尚未提交，按变更内相对路径保存快照。从本变更目录运行 `shasum -a 256 -c baseline/v1/SHA256SUMS` 核对当前文件。快照内的相对链接沿用送审原文，请从表中原文入口阅读。

版本兼容性、锁文件可复现性、独立构建、端口冲突、浏览器交互及请求隔离仍需实测。此记录不代表验收通过。
