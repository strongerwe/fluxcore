# Codex 协作约束

## 分支铁律（优先于快捷指令与连续执行）

- 开发基线固定为 `0.0.1-SNAPSHOT`。代码、文档、配置和 OpenSpec 变更都在该分支上进行，另开开发分支时必须从已同步的 `0.0.1-SNAPSHOT` 切出。
- 修改前、提交前、推送前分别核对当前分支、工作区、跟踪分支及实际推送目标。若在 `main`，先安全切回开发分支。若切换可能覆盖未提交工作，保留现场并说明冲突。
- 禁止在 `main` 直接开发或提交。只有用户当次明确要求合并到 `main`，才可执行该次合并及对应推送。完成后切回 `0.0.1-SNAPSHOT`。历史合并授权、连续执行、`go`、`cp`、`push`、归档和收尾均不授权更新 `main`。

## 工作方式
先阅读 README、ARCHITECTURE、ROADMAP；先给计划及影响范围，再按小任务实现。未经确认不得变更技术栈、服务边界或引入额外基础设施。不得创建远端仓库、推送、删除数据或执行破坏性操作，除非用户明确授权。

用户直接下达项目快捷指令时，按[协作快捷指令手册](doc/Fluxcore-Agent操作快捷指令.md)执行。`wiki log [YYYY-MM-DD]` 仅授权提交并推送对应日期的 FluxCore Wiki 日报。讨论、引用或举例不触发执行。

## Bug 跟踪与防复发

验收截图和体验反馈按 Bug 处理。每次新需求设计前查阅[Bug 防复发清单](doc/FluxCore-Bug防复发清单.md)，按根因排查同类入口，将适用案例关联到验收场景、回归任务和评审证据。修复时同步更新清单和可复用的检查，复发时补充漏检原因。开发验证完成标记为已修复、待验收，用户明确验收后才关闭。

## 每日学习与周报

每天收尾、整理日报或执行 `retro` 时，按[技术学习笔记约定](doc/study/README.md)同步更新当日笔记和索引。工程搭建日提炼 3–5 道模拟面试题，技术实现日 8–10 道，每题附参考回答、追问和验证依据。整理周报时检查本周笔记、补缺并汇总技术成长。单独的 `wiki log` 沿用原发布范围。

## OpenSpec 工作流

1. 检查已有规范和在途变更。首次在仓库根目录初始化 OpenSpec 并配置 Codex，保留已有协作规则。
2. 为每项改动创建变更提案。首个变更为 `initialize-project`，写明需求场景、技术设计、任务清单与验收标准。
3. 评审通过后按任务实现并验证。范围变化时先更新规范并重新评审。
4. 核对测试证据和任务完成情况，通过验收后归档。未通过的任务保持开放。


## 工程
JDK 25、Maven 多模块、统一 BOM；每服务可独立构建部署。建议模块 gateway、auth、user、product、inventory、order、payment、marketing、common、reliable-message-starter；搜索与 AI 模块按阶段加入。禁止循环依赖及共享业务实体。使用 MyBatis-Plus，数据库迁移脚本版本化；迁移工具待确认。

## 双端 API 设计规范

新增业务接口先按 [Admin 与 Mall API 边界规范](doc/api/README.md)明确所属端和数据范围。后台使用 `/api/admin/**`，商城使用 `/api/mall/**`。两端分别维护入口、请求与响应字段、权限校验、OpenAPI 和越权测试。认证协议与内部接口单独管理。

## 前后端联合设计评审

凡涉及前端业务功能，首次提交评审前先列明 Admin、Mall 及其他受影响端（含 Auth 托管页）。按 [前端设计模板](openspec/schemas/fluxcore-java/templates/frontend-design.md) 输出变更目录下的 frontend-design.md，逐端给出页面示意、操作流程、权限、API、异常恢复、移动端布局与验收场景。未涉及的端简述原因和回归边界，不虚构功能。纯后端变更无需此前端附件。

以 design.md 为统一入口，连同规格、适用的数据库设计、接口契约、页面方案与待决问题一次展示、一次确认。确认前不建任务、不编码、不迁移。确认后同一版本统一留存基线、拆分实现和联调任务，已确认范围不再按端重复询问。

## 前端开发规范

- 防止 BUG-004 复发。新增或调整前端功能时，写明目标用户从工作台或首页进入功能的完整路径。后台独立模块检查工作台、顶部中心切换、侧栏和手机抽屉，详情内操作检查上级页面入口。验收须从实际入口点击到达并验证权限，直接访问 URL 仅作补充。
- Mall 和 Admin 使用 Vue 3、TypeScript 严格模式、Vite、Vue Router、Pinia、Axios、Element Plus 和 SCSS。组件采用单文件组件与 `<script setup lang="ts">`，按业务功能组织。ECharts 按后台报表需求引入。
- 两端独立维护 pnpm 锁文件与脚本，记录实际验证的 Node、pnpm 和依赖版本。禁止跨应用导入实现、将前端加入 Maven 聚合或提交依赖目录、构建结果及私有环境文件。
- 统一处理 HTTP 状态、业务错误和 TraceId。区分加载、空结果、失败与拒绝访问。禁止自动重试非幂等写入、在浏览器配置中放入密钥或记录令牌。前端路由守卫只改善体验，资源归属与授权由服务端校验。
- 按受影响应用执行 ESLint、Prettier 检查、类型检查、Vitest 和生产构建，记录桌面及移动端适配、键盘操作与异常场景。跨端变更分别提供证据。

## MyBatis-Plus Mapper 规范

- 新增或修改持久层 Mapper 时，接口必须继承 `com.baomidou.mybatisplus.core.mapper.BaseMapper<T>`。泛型使用本服务对应表的持久化实体，明确 `@TableName` 和 `@TableId` 的列名及主键策略。禁止使用 DTO、Map 或无关实体占位。
- 普通增删改查优先使用内置方法和 Lambda 条件构造器。不得在 Mapper 接口使用 SQL 注解或 SQL Provider。允许 `@Mapper`、`@Param` 等扫描和绑定注解。
- 自定义 SQL 置于模块 `src/main/resources/mapper` 下同名 XML。不得与内置语句重名。保留最小字段投影、权限及归属过滤、事务、锁、版本和更新行数校验。按[Mapper 检查清单](doc/FluxCore-OpenSpec工作流说明.md#mybatis-plus-mapper-检查)验证再交付。

## Java 控制语句规范

- 所有 Java 生产代码、测试、适配器及工具源码中，`if`、`else if`、`else`、普通 `for` 和增强 `for` 必须显式使用 `{}`。允许 `else if` 连写，每个分支都要有自己的块。
- 即便只有一条语句或空循环也不得省略。左大括号与条件同行，非空语句体换行并缩进，右大括号对齐控制语句。
- 每次修改 Java 后，在仓库根目录运行 `java scripts/CheckJavaBraces.java`，零违规才交付。评审时检查嵌套层级与分支归属，详见[工作流检查项](doc/FluxCore-OpenSpec工作流说明.md#java-控制语句检查)。

## Java 重写方法规范

- 生成或修改 Java 生产代码、测试、适配器和工具时，凡实现接口方法或重写父类方法，都必须在方法声明上方单独一行写 `@Override`。包括匿名类、测试替身、泛型实现、接口默认方法重写及 `AutoCloseable.close()`。
- 依据实际继承关系判断。普通重载、静态方法、构造器和仅名称相同的方法不得误标。若编译器拒绝注解，先核对父类型和方法签名，禁止直接删除注解掩盖错误。
- 每次修改 Java 后，在根目录执行 `mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`，再运行 `java scripts/CheckJavaOverrides.java`。源码解析成功且零遗漏才交付，见[工作流检查项](doc/FluxCore-OpenSpec工作流说明.md#java-重写方法检查)。

## Java 类型注释规范

新建 Java 源文件时，在每个顶层类型声明上方添加 Javadoc。若有注解，将 Javadoc 放在首个注解之前。生产代码和测试代码均遵循此规范。

```java
/**
 * 用途说明
 *
 * <p>类型：class；源文件：${NAME}.java</p>
 * <p>创建时间：${DATE} ${TIME}</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since ${DATE}
 */
```

- 用一句中文说明该类型的具体用途。类型按实际声明填写 `class`、`interface`、`enum`、`record` 或 `@interface`。
- `${NAME}` 填写不含扩展名的源文件名。创建时将全部占位符替换为实际值。
- 使用项目本地时间（Asia/Shanghai），日期格式为 `yyyy-MM-dd`，时间格式为 `HH:mm:ss`。`@since` 与创建日期一致，后续编辑保留原创建时间和日期。
- 作者统一为 `stronger`，初始版本为 `1.0.0`。

## 实现
优先简单、可测试；不为未来需求过度抽象。核心状态变更异步，Outbox 与业务写入原子；消费者幂等，不能宣称端到端 exactly-once。关键状态更新需检查前置状态。禁止吞异常、无限重试、硬编码密钥、关闭安全校验以通过测试。

## 验证
每任务运行相关测试及构建；集成测试覆盖真实中间件或明确标注替代环境。输出变更文件、命令、实际结果、未验证项、风险及回滚方法。失败不得伪造成功。关键机制保留实验前后数据、源码入口及 ADR。

## Day 1 指令
先核验 JDK/Maven/Docker 与官方兼容矩阵，按 ARCHITECTURE.md 验证版本基线，报告冲突并在评审通过后实施；生成父工程、服务骨架、健康检查、Compose、环境变量示例和忽略规则。只做基础消息信封及公共组件，不提前实现交易业务。逐个启动依赖，运行构建和健康检查；资源不足时分组启动。最后输出验收报告，等待用户批准后再提交或推送。
