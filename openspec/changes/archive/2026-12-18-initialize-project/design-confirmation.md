# initialize-project 设计确认记录

## v1 · 2026-12-18

研发在收到 Task 08 版本验证报告与九项设计建议后明确回复「参考你的建议 确认设计」。本次确认覆盖 [提案](proposal.md)、五项能力的 AC-001 至 AC-014、[开发设计](design.md)及[版本矩阵](version-matrix.md)。这是首次确认，无前版差异。原文中的待审标记保留为评审时状态，三项待确认问题按下表结论执行。

| 决策 | 确认结果 |
| --- | --- |
| 工程布局 | Maven 父工程聚合 11 个子模块，包含八个可执行应用及 dependencies、common、reliable-message-starter。 |
| 版本管理 | 独立 fluxcore-dependencies BOM，由根工程聚合并导入，避免循环继承。 |
| 本机端口 | gateway、auth、user、product、inventory、order、payment、marketing 依次使用 18080 至 18087，允许覆盖。 |
| 可靠消息 | 保留 Starter 空骨架，公共信封放在 common，不实现消息收发。 |
| Alibaba | 保留 2025.0.0.0-preview，配合 Spring Boot 3.5.11 和 Spring Cloud 2025.0.1。 |
| MySQL | 保留 Server 8.4，在项目 BOM 显式覆盖 Connector/J 为 8.0.33。 |
| RocketMQ | Broker 5.3.2，暂按 Alibaba BOM 管理的 client 和 acl 5.3.1 作为候选，不单独覆盖。 |
| Redis | 默认 Lettuce，按需显式创建 Redisson 客户端，3.51.0 为候选。 |
| 健康检查 | 应用独立启动并检查 Actuator，五类外部连接单独验收。 |

### 确认依据与版本

| 已确认材料 | 原路径 | 可还原版本 |
| --- | --- | --- |
| Day 1 需求与架构 | 根目录 ROADMAP.md、ARCHITECTURE.md | Git `389aa8b1c8544970f887a92091ab2109469bd631` |
| 变更范围 | proposal.md | [v1 提案](baseline/v1/proposal.md) |
| 五份增量规格 | specs/*/spec.md | [v1 规格](baseline/v1/specs/) |
| 开发设计 | design.md | [v1 设计](baseline/v1/design.md) |
| 技术验证 | version-matrix.md | [v1 版本记录](baseline/v1/version-matrix.md) |

无业务数据库变更，无独立数据库设计或迁移 SQL。快照逐字保留原文件，文内相对路径以原变更目录为准。在本变更目录执行 `shasum -a 256 -c baseline/v1/SHA256SUMS` 比对当前材料，同时检查是否新增规格。发现差异先核对受影响场景，重新确认时保留 v1。

### 证据边界

最小工程验证不代替正式工程验收。空仓库构建、八个应用启动、契约测试与正式回归仍待执行。消息收发与重试、Nacos 注册与订阅、事务回归和分布式锁专项验证留给后续变更。本次不授权提交、推送或归档。
