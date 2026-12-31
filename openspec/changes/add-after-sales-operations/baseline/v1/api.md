# 售后运维接口 v1 · 拟议契约

## Admin

前缀 `/api/admin/operations/after-sales`，Gateway 只放行下表精确路径与方法。沿用 [Admin 契约](../../../doc/api/README.md)的员工令牌、响应信封、TraceId、no-store。User 在 /me 返回独立权限 `after-sales-ops:read` 和 `after-sales-ops:recover`。read 为查询必要条件，写入还需启用的管理员、recover 和服务端恢复开关。角色和权限实时复核，已有售后审批、消息处置不自动继承。Gateway 校验身份和路由，Order 复核身份并查询 User，拒绝冒用员工头。授权依赖失败返回 503，禁止写入。

| 方法与相对路径 | 入参 | data 与边界 |
|---|---|---|
| GET /exceptions | stage、reason、cursor 可选 | items 含 caseNo、orderNo、state、stage、reason、updatedAt，另有 nextCursor、checkedAt。仅 Order 本地候选，非全局实时扫描 |
| GET /checks | orderNo 或 caseNo 二选一，cursor 可选 | 按案倒序摘要及下一页，不跨案合并退款 |
| GET /checks/{caseNo} | 无 | caseNo、orderNo、version、amountCent、currency、state、steps、conclusion、checkedAt、decision、records。详情重新采证 |
| POST /checks/{caseNo}/recoveries | 下述 JSON | 202 返回 requestId、eventId、acceptedAt、outcome=ACCEPTED、traceId，表示已排队。重放返回原受理回执 |
| GET /recoveries/{requestId} | 无 | 仅当前员工本人，200 原回执，404 表示本次未查到，不能断言未执行 |
| GET /recoveries | caseNo、orderNo、stage、cursor 可选 | 已受理记录按 id 降序，含时间、掩码员工、案号、阶段、原次数、原因、事件号与受理结果；当前业务结果到详情重查 |

示例仅展示字段，提交时使用详情返回的真实标识与版本。

```json
{"requestId":"754bb693-632f-4ac5-9c33-c3483c9ca64c","eventId":"2167f791-fde5-44f4-b669-d7ae729ef278","version":"3","stage":"REFUND","reason":"BROKER_RESTORED"}
```

- 订单号 FC、售后号 AS 后接 32 位大写十六进制。UUID 为小写规范形式。version 为十进制正整数字符串，金额为整数分，时间为 UTC ISO 8601。stage 为 REFUND 或 RESTOCK，列表 reason 为 DEAD、REVIEW、OVERDUE，处置原因限定 BROKER_RESTORED、ROUTE_REPAIRED。每页 20 条，多取 1 条，游标绑定筛选和员工。拒绝未知及重复字段、越界和不规范编码。
- steps 固定为退款命令、退款结果、回补命令、回补结果。每段返回来源、采集时间、事件与命令号、发送状态、尝试次数、脱敏错误码、消费事实、死信证据、流水匹配结果。未进入、未查到、未知、冲突分开。decision 含 allowed、blockCode、targetEventId，不向无权者返回写入凭据。records 最近 5 条。无原始载荷、地址、买家信息或密钥。
- 400 输入错误，401 会话过期，403 权限不足，404 不存在或非本人回执，409 状态变化、同号异参或已恢复，503 无法安全决策。详情局部缺证返回 200 + UNKNOWN 并禁写；Order 自身不可读则 503。网络中断、5xx 或响应无法解析时先查回执，不自动重试 POST。

## 内部与其他端

Order 并行直连 Payment、Inventory 的各自 `GET /internal/after-sales/{caseNo}/evidence`，固定隔离回环目标，不允许重定向、查询或请求体，网关不代理。两域分别使用随机独立服务凭据，缺失拒启，禁止转发员工令牌。各限 500 ms 含正文，总采集预算 800 ms，超时取消，不重试，锁外执行。按域只读事务返回来源、caseNo、orderNo、commandId、收件状态及摘要、结果发件状态与标识、冲突证据、采集时间。Payment 补充支付号、退款号、金额币种；Inventory 补充退款号和按 SKU 汇总的确认、回补数量。内部字段只用于比对。查询成功且无记录须明确返回 ABSENT，路由 404、认证失败、超时与畸形响应一律 UNKNOWN。

Mall、Auth 无新增接口。实施时更新 Admin OpenAPI 与内部契约，回归 Mall 令牌、错误受众、员工令牌访问内部入口、路径变体及权限撤回。AC-2102–2116。

### 恢复前补充核验

首次命令尚未送达时，下游可能没有案号映射。为避免将“未见案件”当作“原支付有效”，内部 GET 另由 Order 以固定请求头 X-Order-No、X-Payment-No（仅 Payment）传入原单关联键，均取自本地锁外读取的订单，不接受浏览器透传。下游须核对本域原单，独立返回原支付状态及金额、币种，或已确认扣减明细；并按原单与案号分别查找已退款、已回补和冲突。原单缺失或关联不一致即禁止恢复。请求头不得进入访问日志。完整核查（含 Broker）总预算 2 秒，超时保留部分证据并禁写。

死信核查只允许 fc_payment_refund_v1、fc_order_refund_v1、fc_inventory_restock_v1、fc_order_restock_v1 对应的死信队列。各组独立标注 UNKNOWN、FOUND 或 NOT_SEEN。处置写入口仅依赖目标及必要上游证据，未来阶段标为未进入。
