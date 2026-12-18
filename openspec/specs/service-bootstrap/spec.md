# service-bootstrap Specification

## Purpose

提供统一的应用启动和健康检查约定，使开发者可以逐个验证服务骨架，区分应用启动失败、端口冲突和外部依赖不可达。

## Requirements

### Requirement: 独立启动

每个应用 SHALL 有独立服务名、可覆盖的监听端口和启动入口。

#### Scenario: AC-004 逐个启动

- **GIVEN** 未启动其他业务服务，也未配置外部组件凭据
- **WHEN** 分别运行每个应用 JAR 并指定可用端口
- **THEN** 各进程均能独立监听指定端口，停止其中一个不影响其余进程。

### Requirement: 健康端点

各应用 SHALL 提供只返回必要状态信息的 Actuator 健康端点。

#### Scenario: AC-005 检查应用就绪

- **GIVEN** 应用已完成本地启动
- **WHEN** 请求 GET /actuator/health
- **THEN** HTTP 200 且 JSON 的 status 为 UP，不泄露配置或连接详情。

### Requirement: 启动失败可诊断

应用 SHALL 在监听端口冲突时明确报告失败。

#### Scenario: AC-013 端口已被占用

- **GIVEN** 已有进程占用目标端口
- **WHEN** 以该端口启动第二个实例
- **THEN** 第二个实例以非零状态退出，日志标识冲突端口，原进程不受影响。
