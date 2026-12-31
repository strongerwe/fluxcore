## ADDED Requirements

### Requirement: 回补证据只读查询
系统 MUST 按案核验实际库存流水及回补命令。

#### Scenario: AC-2115 多规格核对
- **WHEN** 回补登记存在但任一规格数量不匹配
- **THEN** 返回不一致，不能凭登记行判定已完成

#### Scenario: AC-2116 回补证据不可用
- **WHEN** 内部认证失败或读库失败
- **THEN** 明确不可用，禁止当作无回补
