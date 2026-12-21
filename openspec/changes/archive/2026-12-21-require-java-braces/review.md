# Java 大括号检查 · 2026-12-21

- AC-008：新增 scripts/CheckJavaBraces.java。JDK 25.0.2 下执行 `java scripts/CheckJavaBraces.java`，含检查工具共 129 份源码，违规从 300 降到 0。临时反例 7 处均检出并返回 1，含空语句及嵌套 if/else。正常样例包含字符串和注释，零误报。检查独立于 Maven，已写入 AGENTS.md、OpenSpec 和工作流说明。
- AC-009：55 个既有文件（含 9 个测试文件）补齐 276 个 if、3 个 else、3 个普通 for 和 18 个增强 for。临时 JDK 语法树对比以 HEAD 4cabdd1e 为原始版本，统一处理控制语句下的单句块，比较节点层级、标识符与字面量，55 份一致。抽查循环嵌套、else 归属及多行 SQL。未变更业务契约。
- `mvn -o verify` 构建成功，93 项中 56 通过、37 跳过，失败和错误均为 0。未启用依赖隔离环境的测试，未重启日常服务。OpenSpec 严格检查 15 项通过，Git 空白检查通过。仅涉及 Java 格式，无前端回归范围。
- 回退时独立还原本次源码格式差异即可，无数据或配置迁移。

2026-12-21 用户确认验收通过。Java 大括号规范已同步至 project-structure，整改提交为 `b39f8024`。
