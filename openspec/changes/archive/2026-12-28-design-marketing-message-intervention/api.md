# Admin 营销异常消息契约 · v1 草案

遵循[双端边界](../../../../doc/api/README.md)。下表相对路径统一加 `/api/admin/marketing`。Gateway 和 Marketing 各自验证员工 Access Token、Admin 客户端、aud=fluxcore-admin-api、staff 主体、admin.access 和 User 当前权限。禁止匿名、Mall 令牌和自报身份。查询范围是本营销库全部 GrantBenefit，回执仅本人。两个独立开关为查询和人工恢复，均默认关闭，后者依赖前者。读权简称 R，操作权 W 另须 R。User 的 GET /api/admin/me 仅扩展 permissions 取值。

|方法与路径|权限、输入|成功结果|
|---|---|---|
|GET /grant-messages|R。status 单选 DEAD（默认）、PENDING、SENT。limit 默认 20，上限 50。可选 cursor 绑定状态、dueAt、eventId，严格验证|200，items、nextCursor。按 dueAt、eventId 倒序。空页成功，状态变化可能跨页，刷新回首页|
|GET /grant-messages/{eventId}|R。UUID 精确查询，不受列表状态限制|200，摘要、证据、最近 10 条决定及禁止原因|
|POST /grant-messages/{eventId}/requeue|W。JSON 仅含 requestId（UUID）、revision（详情返回的证据指纹）、reasonCode（BROKER_RECOVERED 或 TRANSPORT_FIXED）|202，requestId、eventId、decision=ACCEPTED、decidedAt、traceId。只表示恢复发件，重复同请求返回原决定|
|GET /grant-receipts/{requestId}|R，按当前 staffId 和请求号定位|200，原决定、原因码和时间。拒绝为 REJECTED。无可见决定 404 RECEIPT_NOT_FOUND，不能推断回滚|

摘要为 eventId、claimId、campaignId、status、attempts、dueAt、lastErrorCode、outcome、acceptedAt。attempts 为当前周期计数，dueAt 是调度时间。详情另含 inboxPresent、benefitPresent、conflict、sampledAt、eligible、blockReason、revision、history。history 仅含处置时间、脱敏员工标识、原因、决定、拒绝原因和旧尝试数。无完整逐次投递日志，不推测消费端死信。时间 UTC ISO 8601，ID 字符串。禁止信封、买家 ID、原始异常、密钥与自由文本。revision 按原事件内容、租约、发件状态及计数、领取和关联证据的稳定字段生成，排除采样时间，不能代替再次授权。

沿用 ApiResponse 和 X-Trace-Id，禁止缓存。400 参数错误，401 令牌失效或越端，403 权限不足，404 查询关闭或非目标事件，409 STATE_CHANGED、ALREADY_ACCEPTED、KEY_REUSED、REQUEUE_DISABLED，503 依赖不可用或 COMMIT_UNKNOWN。业务拒绝在有效请求首次决策时留存，重复先校验权限再返回原决定，换内容拒绝覆盖。开关关闭、权限、格式、拒绝访问与基础设施错误写安全日志，不生成虚假回执。

断连、超时、提交未知仅凭原 requestId 在 1、3、10 秒后查回执，仍无决定停止轮询，展示追踪号与手动查询。不得自动重发 POST。受理后手动刷新详情查业务结果。实施时单独维护 Admin OpenAPI 和双端越权用例，Mall 不增路由。
