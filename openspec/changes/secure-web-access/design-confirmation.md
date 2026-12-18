# secure-web-access 设计确认记录

## 首次确认 · v3.2 · 2026-12-18

用户在明确询问是否批准 v3.2 进入 M2–M7 后回复“确认设计”。依据为提交 `a828a01bb7df847963d213f8ac5b0be91e4f52fd` 的 [四项决策和验收表](baseline-candidate.md)。其中待确认字样保留作历史依据。授权仅限本机独立库、两张表、虚构管理员、后台认证和人员管理开发及联调。不含修改系统信任、hosts、未知存量数据、商城或 main。

| 材料 | 原路径 | 确认内容同步后的快照 |
| --- | --- | --- |
| 提案 | proposal.md | baseline/v1/proposal.md |
| 14 个场景 | specs/admin-access/spec.md | baseline/v1/specs/admin-access/spec.md |
| 技术方案 | design.md | baseline/v1/design.md |
| 数据字典 | database-design.md | baseline/v1/database-design.md |
| 设计依据 | 仓库 doc 下的认证中心总体设计、User 数据库详细设计及 api 目录三份契约 | a828a01 |

v2 差异覆盖 AC-001–012 的本地 HTTPS、类型化主体、会话撤销、四类写操作、密码复核与审计。新增 AC-013、014 资料编辑与恢复。原文与适用附件可由上述提交还原。确认时尚无 SQL，后续 V1 须对照字段、权限及约束核验后执行。依赖兼容、密码性能、建表与并发、执行计划、证书及浏览器联调均待实测。

## 本地 HTTP 联调

2026-12-18，用户要求本机停用 HTTPS，直接使用 IP 和端口。以下配置取代此前的 HTTPS 方案，旧记录仅供追溯。

| 服务 | 地址 | IDEA 联调配置 |
| --- | --- | --- |
| User | `http://127.0.0.1:18082` | staff-local 和 FLUXCORE_USER_SETTINGS |
| Auth | `http://[::1]:18081` | staff-local 和 FLUXCORE_AUTH_SETTINGS |
| Gateway | `http://127.0.0.1:18080` | staff-local |
| Admin | `http://127.0.0.1:5174` | VITE_STAFF_LOCAL=true |

登录从 Admin 发起。Auth 使用独立 IPv6 回环地址，避免同主机不同端口共享登录 Cookie。切换后重新登录，无需 hosts、证书或信任库。保留 PKCE、签名校验、内省、CSRF、服务身份验证和精确回调。HTTP 不加密密码与令牌，禁止对外监听、端口转发或使用真实凭据。部署前另行配置域名、TLS 与 Secure Cookie。MySQL 连接保持原有加密配置。

IDEA 无证书启动三服务，Maven verify 38 项、Admin 单测 28 项均通过，Chrome 与 WebKit 验证了真实登录、本人查询、刷新和退出。

## 历史记录 · 本地联调改用回环 IP

2026-12-18，用户要求本机移除两个域名，部署阶段再考虑域名。本调整替代 D1 中的本地地址，原始确认快照及 M2 的初次验证记录保留。

| 服务 | 本机地址 | 用途 |
| --- | --- | --- |
| Auth | `https://[::1]:18081` | IPv6 回环，OIDC issuer、登录、发现、公钥、内省与退出 |
| User | `https://127.0.0.1:18082` | IPv4 回环，服务间 HTTPS |
| Admin、Mall、Gateway | 127.0.0.1 的 5174、5173、18080 端口 | 原有 HTTP 地址不变，登录从 Admin 发起 |

无需 hosts 映射。Auth 与其他服务分用不同 IP，避免浏览器按同一主机跨端口发送登录 Cookie。两张开发证书的 SAN 使用 IP 类型，分别只包括 ::1、127.0.0.1。换证时同步更新两个服务的 PKCS12、项目 trust.p12 与网关读取的 PEM。仅浏览器使用的 Auth 证书需在本机按地址信任。切换 issuer 后需从 Admin 重新登录。

重新编译后端并经 IDEA 重启三个联调实例。Maven verify 38 项和 Admin 单测 28 项通过，前端静态检查与构建通过。删除两条 hosts 后，WebKit 复验 M5 的真实登录、刷新、权限查询、异常恢复和退出通过。Chrome 已直连 IP，但仍报 ERR_CERT_AUTHORITY_INVALID，未跳过证书验证。

## Admin 退出交互调整

2026-12-18，按用户提出的弹窗交互调整退出流程。登录不变，常规退出从后台原页确认，取消时不清理登录态。Auth 按显式访问令牌撤销关联会话，原来的 Auth 同源表单保留为异常重试入口。未改动 Mall、角色权限、数据库或业务 API。详见[验证记录](m5-verification.md)。
