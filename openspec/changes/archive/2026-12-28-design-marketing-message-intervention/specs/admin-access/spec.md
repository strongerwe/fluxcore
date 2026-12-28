## ADDED Requirements

### Requirement: 营销发件处置独立授权

User SHALL 按在职员工和独立名单派发 marketing-message:read 与 marketing-message:requeue。操作须有读权、ADMIN 身份和操作名单资格。Gateway 与 Marketing MUST 分别校验员工令牌、当前权限和功能开关，写入前在锁内复核。

#### Scenario: AC-M01 读写分离与越端
- **WHEN** 买家、仅持营销活动写权、仅在操作名单或仅在查询名单的员工分别尝试处置
- **THEN** 均不能恢复发送，只有符合读权的员工能查看，直连服务遵守相同规则，不泄露事件存在性

#### Scenario: AC-M02 锁等待期间撤权
- **WHEN** 等锁期间撤销操作权、停用员工或权限服务不可用
- **THEN** 最终复核拒绝或返回不可用，无发件更新，记录脱敏拒绝原因
