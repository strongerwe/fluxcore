# dependency-management Specification

## Purpose

让本地开发与持续集成使用同一 Java 编译目标和可审计的依赖版本，确保版本偏差和构建失败能在提交前被定位。

## Requirements

### Requirement: Java 工具链

工程 SHALL 使用 JDK 25 运行 Maven，并将全部 Java 模块的编译目标统一为 25。

#### Scenario: AC-002 拒绝错误 JDK

- **GIVEN** Maven 使用 JDK 23
- **WHEN** 执行根工程 validate
- **THEN** 构建在编译前失败并提示需要 JDK 25，切换到 JDK 25 后同一检查通过。

### Requirement: 版本集中管理

工程 SHALL 在统一位置管理第三方依赖和构建插件版本，记录显式覆盖原因。

#### Scenario: AC-003 核对实际解析版本

- **GIVEN** 已有评审通过的版本矩阵
- **WHEN** 检查有效 POM、依赖树和插件配置
- **THEN** 各模块实际解析版本与矩阵一致，同一坐标无未说明的版本漂移，冲突可追溯到引入路径。

### Requirement: 完整构建

工程 SHALL 提供不依赖预先安装本项目构件的根目录验证入口。

#### Scenario: AC-012 首次完整验证

- **GIVEN** 可访问依赖仓库，使用空的临时 Maven 本地仓库，未注入中间件凭据
- **WHEN** 以 JDK 25 执行 mvn clean verify 且不跳过测试
- **THEN** 命令退出码为零，全部模块成功，报告列出实际测试数和跳过项；外部集成结果独立记录。
