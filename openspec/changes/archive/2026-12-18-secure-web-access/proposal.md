## Why

2026-12-18 用户希望今天优先完成认证中心，并用管理后台验证人员管理。已确认首版只设管理员和只读人员。当前 Auth、Gateway 仅验证过独立健康端点与断点，Admin 只有模块入口和模拟请求测试，不能证明真实身份与授权。

## 设计调整

2026-12-18 已确认 [v3.2 范围](baseline-candidate.md)。[确认记录](design-confirmation.md)列出材料与未验证项。以下 v2 说明仅记录演进。

用户要求 Auth 负责登录和签发令牌，User 负责人员与角色。v2 取代提交 `4f907a0` 的未实施草案。人员接口和后台账号数据归 User，Auth 不维护员工表。新增内部认证协作与故障验收。

## What Changes

- 先在本地联调环境完成 Admin 真实登录、退出、当前身份和网关转发，再完成员工账号查询、新建、显示名编辑、角色变更、停用与启用。
- 验收重点是两个浏览器会话并存时，角色和状态变更提交后下一次请求立即受限，且重启后状态保留。
- 保留无外部依赖的骨架启动和健康检查。现有未接入的功能仍标明预览，禁止以模拟成功兜底。
- 本次不做商城登录、消费者资料、组织树、自定义角色、菜单编辑、物理删除、密码找回或生产部署。无存量业务数据迁移。

## Capabilities

### New Capabilities

- `admin-access`：运营人员身份认证、会话与账号权限管理。

### Modified Capabilities

无。保留既有 Web 工程、请求隔离、独立启动及追踪契约。

## Impact

涉及 fluxcore-auth、fluxcore-user、fluxcore-gateway、fluxcore-admin 和 User 独占的本地 MySQL 逻辑库 fluxcore_user。新增授权服务及资源服务器依赖，沿用现有 BOM。不新增微服务，不要求其他服务连接认证库。见[设计](design.md)、[验收场景](specs/admin-access/spec.md)、[数据库设计](database-design.md)。
