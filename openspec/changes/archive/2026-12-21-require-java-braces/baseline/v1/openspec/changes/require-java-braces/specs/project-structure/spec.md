## ADDED Requirements

### Requirement: Java 分支与循环必须使用大括号

Java 生产及测试源码中所有 if、else if、else 分支和普通、增强 for 循环 SHALL 使用大括号包围语句体，允许连续的 else if。

#### Scenario: AC-008 检查源码
- **WHEN** 检查包含单句、空语句、嵌套分支或循环的 Java 源文件
- **THEN** 任何省略大括号的语句体都应被指出，字符串、注释中的文本不影响检查结果

#### Scenario: AC-009 修改存量代码
- **WHEN** 对存量源码补齐大括号并运行检查
- **THEN** 无遗漏，保持分支归属、循环范围与原有行为
