# common-foundation Specification

## Purpose

为后续业务提供最小且可验证的跨服务契约，统一请求追踪、响应和事件元数据，同时保持公共代码与业务领域及传输实现分离。

## Requirements

### Requirement: 请求追踪

应用 SHALL 在请求日志和响应中提供一致的 TraceId，隔离不同请求上下文。

#### Scenario: AC-008 连续处理请求

- **GIVEN** 首个请求携带合法 X-Trace-Id，第二个请求未携带
- **WHEN** 依次调用测试端点
- **THEN** 首个请求沿用传入值，第二个生成新值，每次响应头与该次日志一致且不串号。

### Requirement: 响应与异常

公共 API 契约 SHALL 区分成功、参数错误和内部错误，保留 HTTP 状态语义。

#### Scenario: AC-009 验证响应映射

- **GIVEN** 使用仅在测试中注册的示例端点
- **WHEN** 分别模拟正常请求、非法输入和未处理异常
- **THEN** 分别返回 200、400、500，均含 code、message、data、traceId，错误响应不含堆栈或敏感参数。

### Requirement: 消息信封

公共信封 SHALL 定义 eventId、eventType、aggregateId、aggregateVersion、occurredAt、traceId、schemaVersion 和 payload。

#### Scenario: AC-010 序列化往返

- **GIVEN** 构造包含全部字段的示例事件
- **WHEN** 执行 JSON 编码与解码，并另测缺少 eventId 的输入
- **THEN** 完整事件字段值保持一致，缺少事件标识的输入被明确拒绝，测试无需启动 Broker。
