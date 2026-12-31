# 售后接口契约草案 v1

遵循[双端边界](../../../../doc/api/README.md)。以下使用相对路径，实施时分别更新 [Mall OpenAPI](../../../../doc/api/mall.openapi.yaml) 和 [Admin OpenAPI](../../../../doc/api/admin.openapi.yaml)。所有操作要求对应端 Bearer 令牌，响应禁止缓存。ID 按字符串传输，金额以分计，时间为 UTC ISO 8601。订单号沿用 FC 加 32 位大写十六进制，售后号为 AS 加 32 位大写十六进制。

## Mall · /api/mall

| 方法与路径 | 请求 | 返回与限制 |
|---|---|---|
| GET /orders/{no}/after-sales | cursor 可选 | 本人资格、当前案及历史摘要。无案返回空集合，归属不符 404 |
| POST /orders/{no}/after-sales | reason | 首次 201，返回案件。类型、用户、金额、SKU 均由服务端确定 |
| GET /after-sales/{caseNo} | 无参数 | 本人详情和时间线 |
| POST /after-sales/{caseNo}/withdraw | version | 仅待审核，200 |
| POST /after-sales/{caseNo}/return-shipment | version、carrier、trackingNo | 仅待寄回，一次登记，200 |

商城始终由已验证主体限定订单及售后查询。申请原因下拉为 CHANGED_MIND（不想要了）、WRONG_ITEM（商品发错）、OTHER（其他），不采集图片或自由文本。寄回使用模拟承运商 SF、ZTO、YTO、JD，运单去首尾空白，6–40 位 ASCII 字母数字及短横线，首尾字母数字，统一大写。不得使用原寄出单号或重复绑定。页面声明仅模拟，无真实寄件地址。

## Admin · /api/admin

| 方法与路径 | 请求 | 返回与限制 |
|---|---|---|
| GET /after-sales | state、orderNo、caseNo、cursor 可选 | 查询权。单租户，状态默认 ALL，订单号和售后号精确查询二选一 |
| GET /after-sales/{caseNo} | 无参数 | 查询权，含审计摘要和处理进度 |
| POST /after-sales/{caseNo}/review | version、decision、reasonCode | 审核权。APPROVE 不传原因，REJECT 必传 INELIGIBLE 或 EVIDENCE_MISMATCH |
| POST /after-sales/{caseNo}/inspection | version、decision、reasonCode | 验收权。ACCEPT 表示整单可回库，不传原因。EXCEPTION 必传 DAMAGED、INCOMPLETE 或 WRONG_ITEM |

审批触发异步退款或验收通过返回 202，其他有效决策返回 200。只读权不推导自订单、发货、支付权限。仅有查询权显示脱敏退运单尾四位，验收人仅在待验收时可见完整退运单。后台不返回买家身份、收件地址或手机号。库存流水原接口增加 RESTOCK 类型，保持原库存读取权限。

## 原查询兼容

启用售后能力后，商城订单列表与详情、后台履约列表与详情可增加 afterSalesState、dispatchBlocked。商城仅展示本人案件，后台无售后读权时仅给冻结标志。原履约事实保留，未发货且冻结时从 READY 筛选排除，全部列表显示暂停发货，发货按钮必须同时满足原 READY 和未冻结。完成退款不恢复发货。订单查询页有售后读权时用原订单号跳转售后列表，服务端再核权限。ES 搜索结果进入详情后以订单库为准。能力未部署时原响应不增加字段。

## 结构、幂等和错误

- type 枚举为 REFUND_ONLY、RETURN_REFUND，state 及动作前态见[状态表](design.md)。金额和退款额始终相同，前端不传金额。
- 统一信封 code、message、data、traceId。资格为 eligible、type、reasonCode、deadlineAt、amountCent、currentCaseNo、history。原因包括 IN_TRANSIT、EXPIRED、UNSUPPORTED_PROMOTION、ZERO_AMOUNT、UNSETTLED、ACTIVE_CASE、REFUNDED、DISABLED。无资格时 type 为空。历史与后台列表均为 items、nextCursor，最多 20 条，过滤后按自增主键倒序。商城历史可传 cursor。游标绑定主体及筛选，越界拒绝。
- 摘要为 caseNo、orderNo、type、state、amountCent、createdAt、updatedAt。详情增加 version、reason、currency、lines（name、skuId、quantity）、returnShipment、refundAt、restockedAt、allowedActions、timeline（action、at、reasonCode）。可空时间只表示尚无证据。后台附 maskedOperator、traceId 及待核对阶段，商城不返回内部错误、员工和 MQ 信息。
- 写操作为 JSON，拒绝未知字段、重复键及查询参数。每次意图生成 UUID v4 的 Idempotency-Key。version 为非负整数。校验权限及归属后以主体域、主体 ID、请求号查回执，再比较路径和规范化正文；相同请求返回 200 及原案最新事实，异内容 409。首次同号跨订单并发由唯一约束兜底，冲突后在新事务按原主体重查。
- 两端各自提供 GET /after-sales/requests/{requestId}，仅原主体且仍有原操作权限可查，返回 caseNo、action、acceptedAt。丢响应时先查回执再查详情，404 仅表示暂未查到。保留请求号与目标上下文，不持久化令牌、运单或表单。未知期间屏蔽重复动作，重登后仍需按本人原单核对。
- 400 参数错误，401 未认证，403 权限不足，404 资源不可见，409 STATE_CONFLICT、VERSION_CONFLICT、KEY_CONFLICT 或 TRACKING_CONFLICT，503 依赖异常或提交不确定。冲突只读刷新，异常展示追踪号。禁止将请求正文和完整运单写入日志。

示例：买家在订单详情选择“不想要了”，提交 `{"reason":"CHANGED_MIND"}`。待审核版本 0，审核员提交 `{"version":0,"decision":"APPROVE"}`。若为发货前仅退款，返回 202 和 REFUNDING；若为退货退款，返回 200 和 WAIT_RETURN。两种结果均不可显示已退款。
