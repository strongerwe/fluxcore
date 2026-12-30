# 履约接口契约 · v1 草案

沿用[分端约定](../../../../../../doc/api/README.md)和 code、message、data、traceId 信封。Gateway 与 Order 独立匹配原始路径、方法与令牌域，拒绝编码绕行、未知字段、重复参数及请求头伪造身份。订单号及 cursor 为 FC 后跟 32 位大写十六进制。GET 无正文，POST application/json，不接受查询参数，禁止缓存。实施时同步 admin.openapi.yaml 和 mall.openapi.yaml。

## Admin

|方法与路径|输入|成功 data|
|---|---|---|
|GET /api/admin/fulfillments|state 默认 READY，可选 ALL、READY、SHIPPED、RECEIVED、PROCESSING、REVIEW，cursor 可选|履约页，仅匹配履约范围的订单|
|GET /api/admin/fulfillments/{no}|按单号精确查询，无其他参数|后台详情|
|POST /api/admin/fulfillments/{no}/ship|仅 carrier、trackingNo|201 首发，200 同内容重放，返回后台详情|

权限为 fulfillment:read，发货另需 fulfillment:ship。独立受权员工可查询当前单租户全部履约单。详情含 orderNo、fulfillmentState、paidAt、商品 lines（name、skuId、quantity）、shipment 和 timeline。异常仅给原因分类。无地址、手机、买家标识及员工原始 ID。精确查询超范围返回 404。只做模拟物流，不用于真实寄件。

发货示例 {"carrier":"SF","trackingNo":"SF1234567890"}。承运商下拉为 SF 顺丰、ZTO 中通、YTO 圆通、JD 京东。单号去首尾空白、校验 ASCII 字母数字和短横线，6–40 位，首尾为字母或数字，再转大写存储与判重。两端按规范值展示。

## Mall

|方法与路径|输入|成功 data|
|---|---|---|
|GET /api/mall/orders|原 cursor 外可选 tab，ALL、PENDING_PAYMENT、READY、SHIPPED、RECEIVED、CLOSED|原分页项增加 fulfillmentState|
|GET /api/mall/orders/{no}|原契约|原本人详情增加 fulfillmentState、shipment、timeline|
|POST /api/mall/orders/{no}/receive|空对象 {}|200 首次或重放，返回本人订单详情|

本人由已验证身份确定，查询和写入均带归属条件。ALL 保留全部中间状态，待付款和已关闭按交易状态筛选，其余按履约状态。开关关闭时旧 GET 保持原契约，前端不传 tab。ES 关键词搜索独立于履约筛选，详情以订单库为准。

## 共同约定

分页为 items、nextCursor，订单 id 倒序每页 20 条，cursor 只在当前主体范围内解析，不要求上一单仍属原状态。后台摘要仅 orderNo、paidAt、fulfillmentState、shippedAt、receivedAt。shipment 未发货为 null，否则包含 carrier、trackingNo、shippedAt、receivedAt（未收为 null）。timeline 按发生顺序仅列实际 SHIPPED、RECEIVED 的 action、at，后台另有 actorType，商城无操作者。时间为 UTC ISO 8601。状态规则见设计。

400 INVALID_ARGUMENT，401 失效，403 权限不足或跨端拒绝，404 NOT_FOUND 隐藏归属，405 方法不符，409 STATE_CONFLICT 或 TRACKING_CONFLICT，503 DEPENDENCY_UNAVAILABLE。保持既有认证错误语义。超时、断网或 5xx 只用同端详情 GET 核对，查不到结果不能推断失败。写请求不自动重试。
