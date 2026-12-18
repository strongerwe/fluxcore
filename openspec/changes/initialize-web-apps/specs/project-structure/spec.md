## MODIFIED Requirements

### Requirement: 根工程聚合

Maven 根工程 SHALL 使用 io.fluxcore 和 fluxcore-<职责> 命名规则，聚合全部已批准的 Java 模块，排除两个独立 Web 工程。

#### Scenario: AC-001 从根目录构建

- **GIVEN** 在干净工作树中准备好 JDK 25 和 Maven，未安装前端依赖
- **WHEN** 从根目录执行 mvn clean package
- **THEN** Reactor 列出全部获批 Java 模块，每个 Java 应用生成可独立运行的 JAR，库模块保持普通 JAR，构建不调用 Node 或 pnpm。
