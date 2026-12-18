## ADDED Requirements

### Requirement: 本机后台服务发现

系统 SHALL 在显式启用发现时从本机 Nacos 获得可信 User 实例，保持网关原有路径、方法和身份校验。

#### Scenario: AC-001 独立运行
- **WHEN** 未启用发现
- **THEN** 原独立启动和 staff-local 固定路由可用，不需要 Nacos 凭据

#### Scenario: AC-002 注册与路由
- **WHEN** 两服务启用发现并健康注册
- **THEN** 网关按专用分组选择允许的 User 实例，授权读取成功，内部和商城路径仍不转发

#### Scenario: AC-003 拒绝与恢复
- **WHEN** 注册中心无可用实例、查询失败或仅有非许可实例
- **THEN** 拒绝转发并返回 503，恢复后下次请求可用，写请求不重放
