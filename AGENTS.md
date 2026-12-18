# Codex 协作约束

## 工作方式
先阅读 README、ARCHITECTURE、ROADMAP；先给计划及影响范围，再按小任务实现。未经确认不得变更技术栈、服务边界或引入额外基础设施。不得创建远端仓库、推送、删除数据或执行破坏性操作，除非用户明确授权。

用户直接下达项目快捷指令时，按[协作快捷指令手册](doc/Fluxcore-Agent操作快捷指令.md)执行。`wiki log [YYYY-MM-DD]` 仅授权提交并推送对应日期的 FluxCore Wiki 日报。讨论、引用或举例不触发执行。

## OpenSpec 工作流

1. 检查已有规范和在途变更。首次在仓库根目录初始化 OpenSpec 并配置 Codex，保留已有协作规则。
2. 为每项改动创建变更提案。首个变更为 `initialize-project`，写明需求场景、技术设计、任务清单与验收标准。
3. 评审通过后按任务实现并验证。范围变化时先更新规范并重新评审。
4. 核对测试证据和任务完成情况，通过验收后归档。未通过的任务保持开放。


## 工程
JDK 25、Maven 多模块、统一 BOM；每服务可独立构建部署。建议模块 gateway、auth、user、product、inventory、order、payment、marketing、common、reliable-message-starter；搜索与 AI 模块按阶段加入。禁止循环依赖及共享业务实体。使用 MyBatis-Plus，数据库迁移脚本版本化；迁移工具待确认。

## 前端开发规范

- Mall 和 Admin 使用 Vue 3、TypeScript 严格模式、Vite、Vue Router、Pinia、Axios、Element Plus 和 SCSS。组件采用单文件组件与 `<script setup lang="ts">`，按业务功能组织。ECharts 按后台报表需求引入。
- 两端独立维护 pnpm 锁文件与脚本，记录实际验证的 Node、pnpm 和依赖版本。禁止跨应用导入实现、将前端加入 Maven 聚合或提交依赖目录、构建结果及私有环境文件。
- 统一处理 HTTP 状态、业务错误和 TraceId。区分加载、空结果、失败与拒绝访问。禁止自动重试非幂等写入、在浏览器配置中放入密钥或记录令牌。前端路由守卫只改善体验，资源归属与授权由服务端校验。
- 按受影响应用执行 ESLint、Prettier 检查、类型检查、Vitest 和生产构建，记录桌面及移动端适配、键盘操作与异常场景。跨端变更分别提供证据。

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
