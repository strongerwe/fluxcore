# Admin API 设计 · 员工身份与人员权限

**M6.2 进度**　已在联调配置下验证本人查询，见 [M4 报告](../../openspec/changes/archive/2026-12-18-secure-web-access/m4-verification.md)。其余 5 项人员接口已完成[真实会话与数据库验证](../../openspec/changes/archive/2026-12-18-secure-web-access/m6.1-verification.md)，Admin 页面已完成[双会话验收](../../openspec/changes/archive/2026-12-18-secure-web-access/m6.2-verification.md)。先读[双端边界规范](README.md)。本页是首版后台业务接口的人工评审入口，[OpenAPI 3.0.3 文件](admin.openapi.yaml)可供接口工具导入。商城接口、商品管理与订单管理另行设计。

## 1. 调用关系

```text
Admin 5174 ── 登录、换码、退出 ──→ Auth 18081
Admin 5174 ── /api/admin/… ──→ Gateway 18080 ── 原路径 ──→ User 18082
```

浏览器从 Auth 获取访问令牌，按 [总体设计第 3 节](../FluxCore-认证中心与用户权限体系总体设计方案.md) 完成回调。业务请求统一从当前前端来源发出，经 Vite 代理到 Gateway。OpenAPI 的 server 指向本地网关；路径已包含前缀，调用现有 Admin 请求封装时只传 `me`、`staff` 或 `staff/102/role` 等相对片段。

所有接口要求 Admin 访问令牌，`aud=fluxcore-admin-api`、`client_id=fluxcore-admin-web`、`scope` 包含 `admin.access`、`sub=staff:<id>`。User 每次向 Auth 内省令牌，再核对账号启停状态和会话版本，按数据库当前角色推导权限点。两种预置角色均无权访问未登记的业务。人员 ID 取路径，操作者 ID 从已校验的令牌取得，均不能由请求体覆盖。

## 2. 接口与授权矩阵

商品中心 v1 先扩展本人响应的权限枚举。默认模式保留原权限。启用[商品联调](product-admin.md)后，管理员增加 `product:read`、`product:write`、`product:publish`，只读人员仅增加 `product:read`。商品权限不能替代本人或人员管理权限。使用封闭枚举的客户端须在开启联调前更新。

| 方法和完整路径 | 权限点 | 管理员 ADMIN | 只读 READ_ONLY | 成功 |
| --- | --- | --- | --- | --- |
| GET /api/admin/me | self:read | 本人 | 本人 | 200 当前身份 |
| GET /api/admin/staff | staff:read | 允许 | 允许 | 200 分页列表 |
| POST /api/admin/staff | staff:create | 允许 | 403 | 201 新人员 |
| PUT /api/admin/staff/{id}/profile | staff:edit | 允许 | 403 | 200 最新人员 |
| PUT /api/admin/staff/{id}/role | staff:role | 不得自降级 | 403 | 200 最新人员 |
| PUT /api/admin/staff/{id}/status | staff:status | 不得自停用 | 403 | 200 最新人员 |

两个角色首版都能阅读全体员工的基本信息。管理员可以修改本人的显示名。列表已含编辑所需的版本及资料，首版不另设详情接口。预置角色使用固定枚举，无动态角色维护、权限点增删或物理删除接口。消费者与员工分别管理。

## 3. 请求与响应约定

- 业务请求携带 Authorization Bearer。可传 X-Trace-Id，合法值为 1–64 位字母、数字、下划线或连字符。非法或缺失时重新生成。业务响应的头与体使用同一追踪号，私有数据返回 Cache-Control: no-store。
- JSON 响应为 code、message、data、traceId。成功 code 为 OK，失败 data 为 null。前端按 HTTP 状态和 code 分支，禁止依赖提示文字。
- 人员 id 为无前导零的正十进制字符串，最大 9223372036854775807，禁止前端转为浮点数。rowVersion 为 0–9007199254740991 的整数。输入越界返回 400，服务端版本已达上限时禁止递增，返回 500 并告警。时间使用 UTC ISO 8601。列表、单条和本人响应均不返回密码、哈希、令牌、会话版本或内部审计信息。
- 写请求只接受 application/json，必填字段不可为 null。禁止额外字段。登录名去首尾空白并转小写后限 3–64 位 ASCII 字母、数字、下划线、连字符。显示名去首尾空白后 1–64 个字符。客户端应先规范化，服务端重复校验。密码不截断、不去空格。

### 3.1 获取当前员工

登录回调、已登录时重新获得窗口焦点或其他业务操作收到 403 后，调用 `GET /api/admin/me`。返回当次有效的角色和权限点。前端据此展示操作；无论页面是否更新，后端都须重新判定每次写入。

```json
{"code":"OK","message":"成功","traceId":"me-01","data":{"id":"102","login":"staff_b","displayName":"测试员工乙","role":"READ_ONLY","permissions":["self:read","staff:read"]}}
```

### 3.2 人员查询

`GET /api/admin/staff?login=staff_b&page=1&size=20`。不传 login 时查询所有可见员工，传入时精确匹配。page 默认 1，size 默认 20、上限 50。按 id 降序，空页返回空数组并保留匹配总数。

```json
{
  "code":"OK","message":"成功","traceId":"list-01",
  "data":{"page":1,"size":20,"total":1,"items":[
    {"id":"102","login":"staff_b","displayName":"测试员工乙","role":"READ_ONLY","enabled":true,"rowVersion":0,"createdAt":"2026-12-18T04:00:00Z","updatedAt":"2026-12-18T04:00:00Z"}
  ]}
}
```

### 3.3 新建人员

`POST /api/admin/staff` 接收 login、displayName、initialPassword，role 可省略，默认 READ_ONLY。初始密码仅用于隔离测试环境，正式接入前须补齐安全分发与首次改密。密码限 15–128 字符，拒绝常见弱口令，只写不读，禁止放进 URL 或日志。新人员默认启用，rowVersion 为 0。返回 201，data 与列表中单条人员字段相同。登录名大小写规范化后唯一，重复创建返回 409 LOGIN_EXISTS。写入超时先查询，禁止自动重发。

### 3.4 三种更新分开处理

以下示例由管理员 A 对 B 依次操作，每次成功都使用服务端返回的最新版本。各接口仅允许表内请求字段。

| 路径（方法均为 PUT） | JSON 请求体 | 成功后的关键状态 |
| --- | --- | --- |
| /api/admin/staff/102/profile | `{"displayName":"员工乙","rowVersion":0}` | 仅更新显示名，版本 1 |
| /api/admin/staff/102/role | `{"role":"ADMIN","rowVersion":1}` | 版本 2，B 原令牌可执行管理员操作 |
| /api/admin/staff/102/role | `{"role":"READ_ONLY","rowVersion":2}` | 版本 3，B 原令牌下次写入 403，读取 200 |
| /api/admin/staff/102/status | `{"enabled":false,"rowVersion":3}` | 版本 4，会话版本增加，B 所有原令牌失效 |
| /api/admin/staff/102/status | `{"enabled":true,"rowVersion":4}` | 版本 5，B 原令牌仍为 401，重新登录后恢复只读 |

User 在本地事务内按 ID 升序锁定操作者和目标，再检查当前状态、权限、自锁约束和目标版本。过期版本总是 409；版本匹配且值没变时返回 200 当前人员，不递增版本、不重复记成功审计。实际变更与审计必须同事务提交，审计失败一起回滚。两管理员相互停用时，后取得锁的一方不能继续写入。

## 4. 错误与恢复

| HTTP | code | 调用方处理 |
| --- | --- | --- |
| 400 | INVALID_ARGUMENT | 修正字段、范围或非法角色，不接受 profile 夹带 role 等越界字段 |
| 401 | UNAUTHENTICATED | 清理失效身份，提示登录；禁止自动重放写请求 |
| 403 | ACCESS_DENIED | 其他接口最多刷新一次本人权限。本人接口自身 403 时停止刷新，关闭业务入口并提示无后台权限 |
| 404 | STAFF_NOT_FOUND | 已通过权限检查但目标不存在，刷新列表 |
| 409 | LOGIN_EXISTS / STALE_VERSION / SELF_LOCKOUT | 对应改名、刷新版本并重新确认、联系另一名管理员 |
| 500 | INTERNAL_ERROR | 展示追踪号，不输出堆栈 |
| 503 | DEPENDENCY_UNAVAILABLE | 保留当前界面，服务恢复后重新查询，不按旧权限放行 |

```json
{"code":"STALE_VERSION","message":"人员信息已更新，请刷新后重试","data":null,"traceId":"role-02"}
```

按 [RFC 6750 §3](https://www.rfc-editor.org/rfc/rfc6750.html#section-3) 区分 Bearer 挑战。401 缺少凭据时返回 `WWW-Authenticate: Bearer`，令牌无效时使用 `Bearer error="invalid_token"`。403 缺少 admin.access 时使用 `Bearer error="insufficient_scope", scope="admin.access"`。当前角色不足同样返回 403，不引导申请更大 scope，不泄露目标是否存在。网关保留下游挑战头。

同一登录状态下并发 403 合并为一次本人查询。退出或切换账号后忽略旧查询结果。本人查询 503 时禁止按缓存权限执行写入，允许主动重试查询。首次登录必须等本人查询成功后再打开后台。

以上为已匹配业务操作的响应。路由不存在、方法不允许、媒体类型错误分别按 404、405、415 处理。Auth 登录限速的 429 属于认证流程，不能当作人员 API 返回的“登录失败”。

## 5. 评审与验证

- 对六个操作分别验证无令牌、错误端、错误主体、正确身份但缺少 scope；分别经网关和直连 User 复测。Mall 未上线时用受控测试身份，不宣称真实双端联调通过。
- 读操作验证密码字段缺失、列表为空、分页上限和身份隔离。四个写操作均验证只读账号返回 403 且无状态变化。
- 对同一账号按 3.4 顺序进行双会话联调；补测旧版本、互相停用、审计失败、身份服务中断、重复创建与退出后旧令牌重放。
- 关联总体设计 AC-001、003–010、012–014。OpenAPI 描述请求响应结构，无法单独证明授权、并发或撤销行为。
