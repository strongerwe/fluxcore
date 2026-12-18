# infrastructure Specification

## Purpose

复用本机 Docker Compose 环境，分别核对五类外部依赖的连接和认证，保护原有持久化数据并确保私有配置留在开发机。

## Requirements

### Requirement: 基础设施验收

本地集成检查 SHALL 单独报告每种组件的可用性和认证结果。

#### Scenario: AC-006 逐项验证外部依赖

- **GIVEN** 本地环境已初始化且已提供有效凭据
- **WHEN** 按环境手册执行连接检查
- **THEN** MySQL 查询成功，Redis 返回 PONG，RocketMQ 可查询已注册 Broker 状态，Nacos 登录及外部库核对通过，ES 集群为 green 或注明原因的 yellow。

### Requirement: 凭据隔离

工程 SHALL 从外部读取凭据，不得在版本库、日志或验收报告中包含真实密码和令牌。

#### Scenario: AC-011 检查泄密风险

- **GIVEN** 本机存在私有配置
- **WHEN** 检查 Git 跟踪列表、暂存差异和测试输出
- **THEN** 私有配置未纳入版本管理，认证信息均已移除或脱敏。

### Requirement: 认证失败隔离

连接检查 SHALL 标明失败组件，不能用其他组件成功掩盖失败。

#### Scenario: AC-014 无凭据访问

- **GIVEN** ES 已启用认证
- **WHEN** 单独对本机 ES 根路径发起无凭据请求
- **THEN** 返回 HTTP 401，报告明确记录拒绝访问，其他组件的验证仍可继续。
