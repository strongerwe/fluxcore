# project-structure Specification

## Purpose

让新加入的开发者能从仓库根目录构建全部模块，并能从依赖关系判断每个服务的职责，避免业务实现通过共享模块扩散到其他领域。

## Requirements

### Requirement: 根工程聚合

根工程 SHALL 使用 io.fluxcore 和 fluxcore-<职责> 命名规则，聚合全部已批准模块。

#### Scenario: AC-001 从根目录构建

- **GIVEN** 在干净工作树中准备好 JDK 25 和 Maven
- **WHEN** 从根目录执行 mvn clean package
- **THEN** Reactor 列出全部获批模块，每个应用生成可独立运行的 JAR，库模块保持普通 JAR。

### Requirement: 依赖边界

工程 SHALL 保持无环依赖，公共库不得依赖应用，各应用不得引入其他应用实现。

#### Scenario: AC-007 检测越界依赖

- **GIVEN** 能够读取各模块的有效依赖图
- **WHEN** 检查直接和传递依赖以及公共模块内容
- **THEN** 不存在环、跨应用实现依赖或共享业务实体，发现违规时验收报告指出具体模块和路径。
