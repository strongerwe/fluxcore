## ADDED Requirements

### Requirement: 退款证据只读查询
系统 MUST 只向认证通过的 Order 返回按案匹配的最小退款证据。

#### Scenario: AC-2113 核对原支付
- **WHEN** 核查退款命令
- **THEN** 返回消费、结果发件、金额币种与支付匹配事实，不返回用户或完整消息

#### Scenario: AC-2114 来源拒绝
- **WHEN** 缺失或错误的服务凭据、员工令牌直接调用
- **THEN** 拒绝访问，调用方不得据此推断未退款
