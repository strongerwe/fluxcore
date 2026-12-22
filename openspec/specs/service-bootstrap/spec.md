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

### Requirement: 运行中重新打包隔离

在本地 macOS 上，应用构建 SHALL 保留运行中 JVM 已打开的可执行包内容和原启动路径。

#### Scenario: AC-701 强制重新打包

- **WHEN** 九个应用的可执行包已打开，Maven 强制重建普通包并重新打包
- **THEN** 已打开文件内容不变，新路径仍可启动，共享库路径不变。

#### Scenario: AC-702 冷进程首次结算

- **WHEN** Order 冷启动后先重新打包，再经网关以有效买家分别直购及购物车预览并重复请求
- **THEN** 两路均成功，按 TraceId 可区分鉴权、读请求体、地址及商品耗时，未授权请求仍被拒绝。

#### Scenario: AC-703 恢复与交易回归

- **WHEN** 从曾经损坏的进程重启到完整包后分别提交两笔测试订单
- **THEN** 取消和模拟支付分别正常完成，库存状态与订单一致。
