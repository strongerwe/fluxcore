# project-structure Specification

## Purpose

让新加入的开发者能从仓库根目录构建全部 Java 模块，并能从依赖关系判断每个服务的职责，避免业务实现通过共享模块扩散到其他领域。

## Requirements

### Requirement: 根工程聚合

Maven 根工程 SHALL 使用 io.fluxcore 和 fluxcore-<职责> 命名规则，聚合全部已批准的 Java 模块，排除两个独立 Web 工程。

#### Scenario: AC-001 从根目录构建

- **GIVEN** 在干净工作树中准备好 JDK 25 和 Maven，未安装前端依赖
- **WHEN** 从根目录执行 mvn clean package
- **THEN** Reactor 列出全部获批 Java 模块，每个 Java 应用生成可独立运行的 JAR，库模块保持普通 JAR，构建不调用 Node 或 pnpm。

### Requirement: 依赖边界

工程 SHALL 保持无环依赖，公共库不得依赖应用，各应用不得引入其他应用实现。

#### Scenario: AC-007 检测越界依赖

- **GIVEN** 能够读取各模块的有效依赖图
- **WHEN** 检查直接和传递依赖以及公共模块内容
- **THEN** 不存在环、跨应用实现依赖或共享业务实体，发现违规时验收报告指出具体模块和路径。

### Requirement: Java 分支与循环必须使用大括号

Java 生产及测试源码中所有 if、else if、else 分支和普通、增强 for 循环 SHALL 使用大括号包围语句体，允许连续的 else if。

#### Scenario: AC-008 检查源码
- **WHEN** 检查包含单句、空语句、嵌套分支或循环的 Java 源文件
- **THEN** 任何省略大括号的语句体都应被指出，字符串、注释中的文本不影响检查结果

#### Scenario: AC-009 修改存量代码
- **WHEN** 对存量源码补齐大括号并运行检查
- **THEN** 无遗漏，保持分支归属、循环范围与原有行为

### Requirement: Java 重写方法显式标注

生产、测试、适配器和工具中的 Java 源码 SHALL 对显式重写父类方法或实现接口方法的声明添加 @Override。

#### Scenario: AC-010 全仓修复

- **WHEN** 检查 ReliableChannel.close()、其他接口实现、父类重写和匿名类
- **THEN** 漏标报告文件和行号，补齐后无遗漏，原有方法体与签名保持不变

#### Scenario: AC-011 防止误标

- **WHEN** 检查重载、静态方法、普通方法、已标注方法或无法解析的源码
- **THEN** 不要求重复标注或误标，无从解析时检查失败，生成和评审规则均包含此项

### Requirement: 持久层 Mapper 使用 MyBatis-Plus

各服务的 MyBatis 持久层 Mapper SHALL 继承 BaseMapper<T>，T 是本域中映射目标表及主键的实体。常规操作优先使用内置方法及 Lambda 条件构造器，自定义 SQL 由同名 Mapper XML 管理。

#### Scenario: AC-012 生成与评审

- **WHEN** 创建或修改持久层 Mapper
- **THEN** 检查实体与表、主键策略一致，不用 DTO、Map 或无关实体作泛型，不通过注解或 Provider 编写 SQL，不重用内置语句名

#### Scenario: AC-013 自定义查询及写入

- **WHEN** 需要投影、联表、加锁、条件更新或数据库时间表达式
- **THEN** XML 的 namespace 与接口一致，语句与方法对应，参数绑定安全。查询只读所需字段，保留数据归属、状态、事务、行锁、版本条件和受影响行数检查
