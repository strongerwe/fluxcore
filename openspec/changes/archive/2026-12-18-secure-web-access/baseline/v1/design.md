# 认证中心与后台人员管理 · 设计 v3.2（已确认）

[确认范围](design-confirmation.md) · [总体方案](../../../doc/FluxCore-认证中心与用户权限体系总体设计方案.md) · [Admin 契约](../../../doc/api/admin.md) · [双端边界](../../../doc/api/README.md)

按总体方案第 3、5、8、9 节执行协议、会话、错误恢复、界面状态和联调隔离。配置 AC-014 的限速与脱敏，注销采用顶层导航、同源确认和独立 state。

## 一次完整演示

管理员 A 在 5174 登录，创建只读员工 B。使用独立浏览器会话登录 B。A 授予管理权限，B 新建一个测试账号。A 撤回权限，B 用原令牌重试写入得到 403，查询仍可用。A 停用 B 后旧令牌得到 401，再启用也必须重新登录。全程只使用本地测试账号。

## 服务分工

| 组件 | 职责 | 边界 |
| --- | --- | --- |
| Auth · 18081 | 登录表单、OAuth/OIDC、授权码、签发及撤销令牌、登录会话 | 不提供人员管理接口，不直连 User 库，不保存角色副本 |
| User · 18082 | 员工、凭据校验、角色、启停、权限判定与审计 | 唯一持有员工表及密码哈希，不签发令牌 |
| Gateway · 18080 | 校验令牌，转发当前身份和人员接口到 User，透传 TraceId | 仅允许明确的业务路径，移除外部身份头，禁止向外暴露内部接口 |
| Admin · 5174 | 向 Auth 发起登录，通过网关读写人员，按照当前权限展示操作 | 不直接访问 User，不自行判定最终权限 |

```mermaid
sequenceDiagram
    participant B as Admin
    participant A as Auth
    participant G as Gateway
    participant U as User
    B->>A: 授权码登录 + PKCE
    A->>U: 内部校验登录凭据
    U-->>A: 稳定人员 ID、会话版本
    A-->>B: 回调后凭授权码与校验码换取令牌
    B->>G: 带访问令牌请求人员接口
    G->>U: 验签并转发，透传 TraceId
    U->>A: 内省当前令牌是否已撤销
    A-->>U: 返回授权有效性
    U->>U: 按 sub 核对启用状态、会话版本及最新角色
    U-->>G: 操作结果或拒绝原因
    G-->>B: 原状态码与追踪标识
```

- Admin 使用现有 Vite 代理。新增登录、回调、人员列表、创建、编辑显示名及改角色和启停确认框。只读账号隐藏写入口。键盘可操作，列表有加载、空态和失败反馈，401 清理登录态，403 最多刷新一次权限，本人接口自身 403 停止刷新，409 提示重新加载。禁止自动重试写入。
- 显式启用本地联调配置，数据库或密钥缺失时联调启动失败；默认骨架不注册受保护业务接口，保持原有健康检查。管理端预览与联调明确区分，禁止认证失败回落到有写权限的模拟页面。

## 登录与权限判定

沿用 Boot 3.5.11 的 BOM，本地 POM 管理 Spring Authorization Server 1.5.6 和 Spring Security 6.5.8，实际编译兼容性待测。使用公开客户端 `fluxcore-admin-web`、授权码 + PKCE S256、OIDC，回调严格限定 `http://127.0.0.1:5174/auth/callback`。认证中心 issuer 使用 `https://auth.fluxcore.test:18081`，只用于本机开发。浏览器使用经过验证的 OIDC 客户端库处理 state、nonce 与校验码，不放客户端密钥；一次性事务参数回调后清除，令牌仅留内存，不签发刷新令牌。登录表单保留 CSRF 防护，仅允许指定来源跨域。

### 登录与服务间信任（AC-001、002、011）

1. 密码仅提交至 Auth 的登录入口。Auth 使用 Spring Security AuthenticationProvider 调用 User 的内部 `POST /internal/staff/authenticate`。User 在库内查找账号，在服务内比对哈希，成功仅返回人员 ID 与会话版本。外部统一提示登录失败，不泄露账号存在性。
2. 用户登录后，Auth 复用已有登录会话前调用 User 内部状态查询，核对启用状态与会话版本。停用后拒绝旧会话换取新授权。JWT 的 sub 使用 `staff:<id>`，业务 scope 包含 admin.access，携带 session_version，不将角色作为权限依据。
3. 内部调用只在受限网络中使用，联调仅绑定回环，采用有身份验证的服务间通道。Auth 访问 User 的凭证校验与状态查询须验证独立服务身份，User 访问 Auth 的标准 introspection 端点使用单独的保密客户端。两类服务凭据彼此隔离，均从本机私有配置读取。本机也验证 TLS，User 使用 https://user.fluxcore.test:18082。浏览器令牌不能代替服务凭据，日志不得记录请求体或认证头。

### 请求与撤权（AC-003 至 010、012）

- 访问令牌建议有效 10 分钟。Gateway 和 User 各自校验签名、发行方、时效、受众 `fluxcore-admin-api` 与客户端标识，不接受 ID Token。User 向 Auth 内省有效授权，Auth 只检查本地授权记录，不再回调 User，避免循环调用。
- User 每次按 sub 查询启用状态、会话版本与最新角色。改角色仅推进行版本，降级后旧令牌读可用、写 403。停用推进会话版本，旧令牌返回 401，重新启用后仍须登录。写入时在同一事务内重新校验操作者并写入审计。服务间网络调用在事务外完成。
- 退出时撤销当前登录会话的所有关联授权、失效 Auth 登录会话并清除浏览器状态。单实例首版允许签名密钥与授权记录驻留内存，Auth 重启后重新登录；User 重启不得重置员工及角色。
- 首版以每次请求增加一次内省和一次本地账号查询换取撤销即时生效。内省失败、账号库不可用等依赖异常返回 503，不按旧角色放行。登录时 User 不可用则阻止发令牌。设置有限超时，不自动重试写请求。

参考 [Spring Authorization Server 的 SPA 指南](https://docs.spring.io/spring-authorization-server/reference/guides/how-to-pkce.html) 和 [OWASP 授权检查建议](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)。

## API 与验收对应关系

登录及退出由 Auth 处理。以下全部 /api/admin 路径由 Gateway 转发到 User，不改写路径。

| 路径或动作 | ADMIN | READ_ONLY | 验收 |
| --- | --- | --- | --- |
| 认证中心登录、回调、撤销和退出 | 本人 | 本人 | AC-001 至 004 |
| GET /api/admin/me | 本人 | 本人 | AC-001、003 |
| GET /api/admin/staff | 按登录名筛选、分页 | 同左 | AC-005、006 |
| POST /api/admin/staff | 新建，默认只读 | 拒绝 | AC-005、006 |
| PUT /api/admin/staff/{id}/profile | 仅修改显示名并传预期版本 | 拒绝 | AC-006、013 |
| PUT /api/admin/staff/{id}/role | 指定角色与预期版本 | 拒绝 | AC-006、007、009 |
| PUT /api/admin/staff/{id}/status | 启用或停用并传预期版本 | 拒绝 | AC-006、008、009 |
| 联调重启与默认启动 | 验证数据及健康状态 | 同左 | AC-010 |

业务响应沿用 ApiResponse，协议端点保留标准格式。错误分为参数错误 400、身份失效 401、无权操作 403、资源不存在 404、重复账号或版本冲突 409。禁止记录密码、令牌和授权码。管理操作和审计在同一事务完成。

## 验证与回退

按[验收场景](specs/admin-access/spec.md)先验证拒绝路径，再执行双会话演示。记录脱敏后的方法、状态码、TraceId、数据库结果及截图。复跑 Maven、Admin 单测与生产构建，以及原有健康检查。具体数据约束见[数据库设计](database-design.md)。回退先关闭联调入口，恢复上一个应用版本，保留数据及审计记录。

## v2 历史评审范围

已确定两种预置角色和服务边界。相对 v1，人员接口、凭据校验、审计及建表脚本移至 User。AC-001 至 010 的业务目标保留，新增 AC-011、012 验证内部访问和依赖中断。评审重点是 User 独占库、内部认证与授权内省的成本。只在确认后进行本地初始化和开发。
