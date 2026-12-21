# BUG-006 开发验证 · 2026-12-21

2026-12-21 用户确认 BUG-006 验收通过，已关闭。4 项任务完成，AC-010、AC-011 已同步至 project-structure 主规格。以 ReliableChannel.close() 的 IDEA 提示为复查入口。未重启服务，未在 IDEA 内复查提示。

## AC-010 全仓核查

JDK 25 执行 `mvn -o -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt` 后运行 `java scripts/CheckJavaOverrides.java`。144 个文件含检查器自身，修复前 12 处，修复后 0 处。购物车 1、库存 1、营销 4、订单 4、支付 1、可靠消息 1，均为 close()。逐行核对已有 Java 文件，仅增加 12 行 @Override。回滚时可单独撤销这 12 行和本次检查工具及规范，无数据变更。

## AC-011 生成与验证

- 临时样例的泛型接口实现、父类方法和匿名 Runnable 共命中 3 处，补齐后 0 处。重载、静态方法、普通 close() 和已标记 toString() 无误报。未知父类导致非零退出。
- AGENTS.md、OpenSpec 生成上下文及实施检查、工作流说明和 Bug 清单已同步。检查器聚合工程类路径用于检查标注，单模块依赖正确性仍由 Maven 验证。
- `java scripts/CheckJavaBraces.java` 检查 144 个文件，零违规。沙箱内 Mockito 不能附加到测试 JVM，沙箱外重跑 `mvn -o verify` 构建成功，97 项中 57 通过、40 跳过，零失败、零错误。未启用独立集成环境。OpenSpec 严格检查 17 项通过，Git 差异空白检查通过。
