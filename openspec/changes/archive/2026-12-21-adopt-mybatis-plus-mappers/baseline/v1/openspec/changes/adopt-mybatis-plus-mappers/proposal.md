## Why

用户要求参考 fdps-system，统一 FluxCore 的 MyBatis-Plus Mapper 生成方式。对照 SysUserInfoMapper 和 SysUserInfoGatewayImpl，参考工程通过实体泛型继承 BaseMapper，并用 Lambda 条件查询。FluxCore 在 User、Product、Inventory 有 5 个独立 Mapper，使用 29 处 SQL 注解。员工写入方法 insert、update 还有与继承语句重名的风险。

## What Changes

- 约束持久层 Mapper 继承 BaseMapper<本域实体>，通用操作优先复用现有方法，复杂语句放在对应 XML。
- 增加生成及评审检查，区分表实体、结果投影和接口响应，防止敏感字段随默认查询暴露。
- 保持表结构、事务、权限、对外接口及服务边界不变。业务 JDBC 代码、服务分层及依赖升级不在范围内。

## Capabilities

### Modified Capabilities

- project-structure 增加 Mapper 继承、SQL 位置及行为兼容性要求。

## Impact

涉及 Java 开发约束和 OpenSpec 规则。存量改造涉及账号、商品、库存的持久层及其回归验证。无破坏性接口或数据迁移。
