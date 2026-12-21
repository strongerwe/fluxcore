# Fluxcore-Agent操作快捷指令

在 FluxCore 项目的 Agent 对话框里直接输入指令，每行一条。这些是对话约定，不会修改终端命令或 Shell 别名。尤其注意，终端里的 `cp` 是复制文件，只有在本对话约定中才表示提交并推送。

## 分支铁律

所有开发以 `0.0.1-SNAPSHOT` 为基线，包含文档和配置。新开发分支从同步后的该分支创建。禁止直接在 `main` 开发或提交。只有用户当次明确要求合并到 `main` 才能执行合并及对应推送，完成后切回 `0.0.1-SNAPSHOT`。此规则优先于连续执行和所有快捷指令。

## 连续执行

用户已授权在明确交付范围内连续执行常规步骤。设计确认后按任务清单推进，验证通过后分阶段提交并推送到当前开发分支的同名远端分支，无需逐次输入 `go` 或 `cp`。用户限定只规划、暂不编码或暂不提交时，以当次要求为准。新增范围、重要设计变更、不可逆操作和单独的 Wiki 发布仍按各自授权处理。

## 快速上手

| 我想做什么 | 输入 |
| --- | --- |
| 在 IDEA 同时启动商城和后台 | `run mall auth` | 按[商城身份联调](local-infrastructure.md#商城身份联调)在 IDEA 启动商城、User、Auth 和 Gateway，检查商城发现文档与首页。切换已运行配置前提示会话影响。 |
| `run web` |
| 只启动商城或管理后台 | `run mall` 或 `run admin` |
| 启动网关和认证中心 | `run gateway auth` |
| 查看前后端运行状态 | `app ps` |
| 看今天还剩什么 | `today` |
| 看哪些内容还没提交、哪些提交还没推送 | `status` |
| 把当前修改提交到本地，由 Agent 写说明 | `commit` |
| 自己写提交说明 | `commit docs: 补充本地环境管理手册` |
| 只推送此前的本地提交 | `push` |
| 提交当前修改并推送 | `cp` |
| 收尾并生成本地日报、学习笔记和面试题 | `retro` |
| 汇总本周成果和技术成长 | `weekly` |
| 整理今天的工作日报并发布到 GitHub Wiki | `wiki log` |
| 检查基础设施是否可用 | `health` |

下文的 `<服务>`、`<主题>` 等是占位符，使用时替换成实际内容，不保留尖括号。方括号表示可省略，例如 `commit [说明]` 可直接输入 `commit`。

## 1. Git 操作

修改、提交和推送前核对工作区、暂存区、分支和远程目标。在 main 上收到开发指令时先安全切回 0.0.1-SNAPSHOT。若可能覆盖本地修改，保留现场。单独执行 `cp` 或 `push` 不得更新 `main`。

| 指令 | 执行内容 |
| --- | --- |
| `status` | 显示当前分支、跟踪分支、领先或落后数量，以及已暂存、未暂存、未跟踪的文件。 |
| `diff` | 汇总尚未提交的修改、新增和删除，说明影响范围，不改文件。 |
| `review` | 审查未提交变更，按严重程度列出问题、文件位置和测试缺口，不自动修复。 |
| `commit [说明]` | 检查并提交执行时所有有效改动，包括已暂存、未暂存和应纳入版本管理的新文件。仅生成本地提交。 |
| `commot [说明]` | `commit` 的容错别名，行为完全相同。 |
| `push` | 推送当前分支上所有尚未同步的提交。保留工作区和暂存区的未提交修改。 |
| `cp [说明]` | 先执行 `commit`，成功后执行 `push`，包括此前未推送的提交。若没有新改动，仅推送已有提交。 |
| `pull` | 从跟踪分支拉取更新，优先快进。分支分叉、存在冲突或可能覆盖本地修改时暂停，保留现场。 |

**提交说明**。提供说明时原样使用。省略说明时，Agent 根据实际差异生成中文 Conventional Commits 标题。没有有效变更时不创建空提交。

| 类型 | 使用场景 | 示例 |
| --- | --- | --- |
| `feat` | 新功能 | `feat: 新增订单查询接口` |
| `fix` | 缺陷修复 | `fix: 避免重复扣减库存` |
| `docs` | 文档 | `docs: 补充协作快捷指令` |
| `refactor` | 重构 | `refactor: 拆分订单状态转换逻辑` |
| `perf` | 性能优化 | `perf: 优化库存预占查询` |
| `test` | 测试 | `test: 补充幂等消费用例` |
| `chore` | 工程维护 | `chore: 配置本地基础设施` |
| `build` | 构建与依赖 | `build: 统一 Maven 插件版本` |

**示例**。昨天已有一个本地提交，今天又修改了手册。此时输入 `push` 只推送昨天的提交。输入 `cp docs: 更新手册` 则先提交今天的修改，再把两个提交一起推送。

若提交失败，`cp` 停止执行。若提交成功但推送失败，保留本地提交，解决问题后用 `push` 重试。成功后报告分支、提交号和同步状态。

## 2. Docker 基础设施

默认只操作 [compose.yaml](../compose.yaml) 中的 FluxCore 服务。连接、认证、数据卷和排障步骤见[本地 Docker 环境管理手册](local-infrastructure.md)。

| 指令 | 执行内容 |
| --- | --- |
| `up [服务]` | 创建或启动指定服务和必要依赖，检查就绪状态。省略服务名时启动全部。 |
| `stop [服务]` | 停止指定服务，省略服务名时停止全部。保留容器和数据卷。 |
| `restart <服务>` | 重启指定服务并验证可用性。调整配置后用 `up <服务>` 应用变更。 |
| `ps` | 查看容器状态、健康检查、端口、CPU 和内存占用。 |
| `logs <服务>` | 查看近期日志，提取错误、可能原因和排查建议，隐藏凭据。 |
| `health` | 验证 MySQL 连接、Redis 认证、RocketMQ 注册与 Broker 响应、Nacos 登录与外部存储、ES 集群状态。 |

服务名可用 `mysql`、`redis`、`namesrv`、`broker`、`nacos`、`elasticsearch`。对话中 `rocketmq` 表示 NameServer 和 Broker 两个服务，`es` 表示 Elasticsearch。例如 `logs rocketmq` 查看两份日志，`restart es` 只重启 Elasticsearch。

## 3. 工程开发

Java 构建和测试统一使用 JDK 25，先通过 `mvn -v` 核对实际运行版本。工程骨架或目标模块尚未创建时，说明缺少的前置条件。

| 指令 | 执行内容 |
| --- | --- |
| `build` | 执行 `mvn clean package`，汇报模块构建结果和产物。 |
| `test` | 执行 `mvn test`，汇报测试数量、失败和跳过情况。 |
| `verify` | 执行 `mvn clean verify`，说明实际运行的检查及未覆盖的集成测试。 |
| `check` | 检查开发环境、依赖、工程与配置，列出风险和待验证项。 |
| `run <模块>` | 在 IDEA 中启动指定应用并验证，支持多个目标，详见下表。 |
| `debug <问题>` | 复现和定位问题，给出证据与修复建议，默认不修改代码。 |
| `fix <问题>` | 按已确认范围修复问题并执行回归验证，遵守 OpenSpec 评审要求。 |
| `doc <主题>` | 在 `doc/` 下创建或更新对应的 Markdown 文档，例如 `doc Nacos 配置管理`。 |

### 在 IDEA 中启动项目

直接在对话中输入 `run web` 即可启动两个前端。Agent 通过 IDEA MCP 在当前 FluxCore 项目中启动各自的运行配置。打开 IDEA 底部的 **Run（运行）** 窗口，按配置名切换标签查看实时日志。调试日志在 **Debug（调试）** 窗口。

| 指令 | 执行内容 |
| --- | --- |
| `run mall` / `run admin` | 单独启动用户商城或管理后台。 |
| `run mall auth` | 按[商城身份联调](local-infrastructure.md#商城身份联调)在 IDEA 启动商城、User、Auth 和 Gateway，检查商城发现文档与首页。切换已运行配置前提示会话影响。 |
| `run web` | 分别启动 Mall、Admin，保留两个控制台。 |
| `run order` / `run gateway auth order` | 启动一个或多个指定服务，多个目标用空格分隔。 |
| `run backend` | 启动下表中的九个 Java 服务，逐个报告健康状态。 |
| `run all` | 启动两个前端和九个 Java 服务，不操作 Docker。 |
| `app debug order` | 用 IDEA Debug 启动指定 Java 服务，保留断点。原有 `debug <问题>` 用于排障。 |
| `app ps [目标]` | 查询 IDEA 运行状态、监听端口和健康结果。省略目标时检查全部应用。 |
| `app logs admin` | 查看指定应用的当前控制台，汇总启动信息和近期异常，隐藏凭据。 |
| `app restart mall` / `app stop web` | 重启商城或停止两个前端。仅操作已核实属于本项目的目标实例。 |

`app stop` 和 `app restart` 必须指定目标，支持单个模块、多个模块或分组 `web`、`backend`、`all`。单独输入 `stop`、`restart`、`logs`、`ps` 仍按第 2 节操作 Docker。

| 目标 | 本机 IDEA 运行配置 | 默认端口 |
| --- | --- | ---: |
| `mall` | FluxCore Mall | [5173](http://127.0.0.1:5173/) |
| `admin` | FluxCore Admin | [5174](http://127.0.0.1:5174/) |
| `gateway` | GatewayApplication | 18080 |
| `auth` | AuthApplication | 18081 |
| `user` | UserApplication | 18082 |
| `product` | ProductApplication | 18083 |
| `inventory` | InventoryApplication | 18084 |
| `order` | OrderApplication · [联调 JAR 配置](local-infrastructure.md#订单确认与下单联调) | 18085 |
| `payment` | PaymentApplication（联调用 FluxCore Payment JAR，见[本地配置](local-infrastructure.md#主动取消和本地模拟支付)） | 18086 |
| `marketing` | FluxCore Marketing JAR（[本机配置](local-infrastructure.md#营销中心与权益交易)） | 18087 |
| `cart` | CartApplication · [联调配置](local-infrastructure.md#收货地址和购物车联调) | 18088 |

**启动与验证约定**

1. 启动前核对 IDEA 项目、运行配置和端口。已在 IDEA 正常运行的实例直接复用。发现外部进程占用时报告归属，不强杀或自动换端口。若 IDEA 不可用或缺少配置，说明原因，不静默改为后台启动。
2. 前端使用各自目录的 Node 24.22.3、pnpm 11.25.0 和 `dev` 脚本。新环境先在每个应用目录执行 `pnpm install --frozen-lockfile`。本机 IDEA 配置未提交，其他机器可从各自的 `package.json` 创建运行配置。详见 [README](../README.md)。
3. 前端检查首页 HTTP 200 和页面标题。Java 使用 JDK 25，检查对应端口的 `/actuator/health` 返回 `UP`。逐项报告配置名、地址、验证结果及失败原因。应用就绪不代表中间件或交易链路已通过验证。

## 4. OpenSpec 协作

遵循 [AGENTS.md](../AGENTS.md)。第一项变更为 `initialize-project`。以下是对话指令，Agent 按本机 OpenSpec 版本执行对应操作。

| 指令 | 执行内容 |
| --- | --- |
| `spec init` | 检查已有规范，初始化 OpenSpec 和 Codex 集成，保留现有协作规则。 |
| `spec new <变更名>` | 准备提案、设计、需求场景与验收标准。涉及前端业务时同步输出各端页面方案，联合确认后才拆任务。例如 `spec new initialize-project`。 |
| `spec list` | 列出在途变更、任务进度和阻塞项。 |
| `spec review` | 一并展示规格、服务设计、各受影响端的页面示意和接口、适用的数据库设计与风险，汇总待确认事项。 |
| `spec apply` | 按任务实施已评审通过的变更，逐项验证。范围变化时先更新提案并重新评审。 |
| `spec verify` | 对照需求场景和验收标准核验实现与测试证据，列出缺口。 |
| `spec archive` | 归档已通过验收的变更，未完成的任务保持开放。 |

存在多个在途变更时，可在指令末尾指定名称，例如 `spec verify initialize-project`。目标不明确时先确认。`verify` 运行 Maven 验证，`spec verify` 检查需求是否得到满足。

## 5. 项目进度与学习

以 [ROADMAP.md](../ROADMAP.md)、[架构设计](../ARCHITECTURE.md)、OpenSpec 任务和实际验证结果为依据。

| 指令 | 执行内容 |
| --- | --- |
| `today` | 列出今天已完成、待完成、阻塞的任务和预计剩余时间。 |
| `next` | 说明下一项任务的目标、方案、影响范围、验收标准和预计耗时。 |
| `go` | 开始执行上一轮明确的下一项任务，沿用已确认的范围和限制。 |
| `progress` | 对照 [ROADMAP.md](../ROADMAP.md) 的当前计划汇总里程碑、进度、偏差和风险。 |
| `done` | 验收当前任务，依据证据更新对应清单。未通过的项目保留未完成状态。 |
| `summary` | 在对话中总结阶段成果、遗留问题及下一步。 |
| `study <主题>` | 结合项目讲解技术原理、源码入口与可复现实验，例如 `study RocketMQ 消费重试`。 |
| `retro` | 更新本地[工作日报](../Daily-Work-Report.md)和[每日技术学习笔记](study/README.md)，附可复现实验及面试题。工程搭建日 3–5 题，技术实现日 8–10 题。不自动发布到 Wiki。 |
| `weekly` | 汇总本周交付、风险和下周计划，按[周报约定](study/README.md)检查并补齐每日学习笔记，在周报中整理技术成长、复习题和下周实验。默认在对话中输出周报。 |
| `wiki log [YYYY-MM-DD]` | 整理指定日期的工作日报，提交并推送到 GitHub Wiki 的 [DailyWorkReport](https://github.com/strongerwe/fluxcore/wiki/DailyWorkReport)。默认使用上海时间当天的日期。 |
| `handoff` | 生成新会话可用的交接文档，记录关键决策、分支、验证结果、未完成项和下一步，排除凭据。 |

### 发布 Wiki 日报

当天直接输入 `wiki log` 即可，无需先执行 `retro`。补写或更新历史日报时指定日期，例如 `wiki log 2026-12-18`。

1. 读取对应日期的本地日报，结合 Git 记录、OpenSpec 任务和实际验证结果核对进展。缺少本地日报时直接根据可核实的记录整理。没有可靠依据时不发布。
2. 沿用页面格式，写明今日结论、交付与验收、技术复盘、遗留问题和次日待办。区分已验证结果与计划，移除敏感信息，把仓库相对链接改为可访问的 GitHub 链接。
3. 同步独立 Wiki 仓库，仅编辑 `DailyWorkReport.md`。按日期匹配二级标题，已有当天记录就合并更新，保留手写补充和其他日期的内容。没有变化时不重复提交。
4. 仅提交并推送这次日报变更，核对远程提交号，返回页面链接、日期和同步结果。推送失败时保留本地提交，重试前先核对远程状态，避免重复发布。

## 6. 默认执行边界

- 默认中文回复。简单指令只汇报结果、关键证据和仍需处理的问题。失败时先排查，明确哪些步骤未执行。
- 提交前排除密码、密钥、本地私有配置、IDE 文件和构建产物。发现疑似敏感内容时先指出风险，不将其提交或推送。
- 除上文已授权的连续执行外，主仓库仅由 `commit`、`commot`、`cp` 或明确的自然语言授权触发提交。仅 `push`、`cp` 或明确授权触发主仓库推送。`done`、`go` 和 `spec archive` 均不附带提交或推送。
- 单独执行 `wiki log` 仅授权发布 FluxCore Wiki 日报，不修改 Wiki Home 或主仓库，也不推送无关提交。
- 不默认强制推送、覆盖未提交修改、清空数据库、删除数据卷或执行其他破坏性操作。
- 指令出现在讨论、引用或示例中时不触发操作。新会话可先发送「请读取 doc/Fluxcore-Agent操作快捷指令.md，按其中的约定协作」。
