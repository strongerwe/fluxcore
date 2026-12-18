# Mall 本人信息接口 · 本机 v1

启用 [商城身份联调](../local-infrastructure.md#商城身份联调)后开放本人查询。见[消费者身份方案](../../openspec/changes/archive/2026-12-18-add-mall-identity/design.md)，字段定义见 [Mall OpenAPI](mall.openapi.yaml)。登录、注册和退出由 Auth 托管，独立于本契约。

## GET /api/mall/me

Mall 通过 Gateway 访问 User。只读、幂等，无请求体和查询参数。必须携带商城 Bearer 令牌。可传 X-Trace-Id。两个服务分别验证签名、时效、商城 issuer、fluxcore-mall-web、唯一受众 fluxcore-mall-api、mall.access 和 customer:<数字 ID>。User 内省后核对当前账号和会话版本，仅按主体读取本人。无需员工权限。

成功返回 200。响应头包含 Cache-Control 为 no-store 及与响应体相同的 X-Trace-Id。仅记录追踪号、操作、结果和耗时，禁止记录令牌和返回的个人资料。

```json
{"code":"OK","message":"成功","data":{"id":"42","login":"buyer42","displayName":"小禾"},"traceId":"mall_me_42"}
```

| 验收请求 | 预期结果 |
| --- | --- |
| 消费者 A 携带伪造的员工身份头 | 忽略身份头，仍只返回 A |
| 已登录但传入 ownerId、其他参数或请求体 | 400 INVALID_ARGUMENT |
| 未登录、员工令牌、会话过期或已停用 | 401 UNAUTHENTICATED |
| 有效消费者令牌缺少 mall.access | 403 ACCESS_DENIED |
| 内省或数据库不可用 | 503 DEPENDENCY_UNAVAILABLE，保留手动重查入口 |

错误响应沿用相同包装和响应头，data 为 null。上述用例须覆盖网关与直连 User。还需反向验证商城令牌访问已开放后台接口返回 401。
