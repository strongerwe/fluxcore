# 接口速查 · v1

两份 OpenAPI 以[已归档的订单契约](../archive/2026-12-21-complete-order-flow/design.md)为基础，包含受影响的订单读写及原支付路径，未重定义登录、人员、商品、购物车及地址接口。路径均经 Gateway 18080，新增营销操作转发到 18087，订单仍走 18085。Admin 与 Mall 分端 DTO、错误及测试。HTTP 状态和业务 code 同时处理，响应外壳 code、message、traceId、data。UTC 使用 ISO 8601，金额为人民币分，UI 按北京时间显示完整日期，订单和权益状态均以服务端为准。

## [Admin](admin.openapi.yaml) · /api/admin/marketing

| 方法和相对路径 | 关键数据与行为 |
| --- | --- |
| GET /campaigns、GET /campaigns/{campaignId} | marketing:read。列表必传 kind，游标可选。详情含规则、状态、quota、version |
| POST /campaigns、PUT /campaigns/{campaignId} | marketing:write。创建或完整替换草稿，requestId 必传，更新另带 version。首次创建 201，重放 200 |
| POST /campaigns/{campaignId}/publish、/stop | marketing:write。requestId、version。只允许 DRAFT 发布，PUBLISHED 且未结束可停止。不可恢复、不可删除 |
| GET /operations/{requestId} | 原员工且仍具写权。超时按操作号查回执，404 只能说明暂未定位。对同键同参先查回执，不能先因旧版本拒绝 |
| GET /campaigns/{campaignId}/progress | marketing:read。剩余 = quota − queued − issued。failed 表示终态未发放，oldestQueuedAt 在无积压时为 null |

写操作按 staffId、requestId、请求方法、目标、规范化正文审计，未授权不返回回执。发布请求需先复查规则和当前商品状态，再按版本和最新角色提交，避免长时间持锁查商品。营销读权不包含交易查询。

~~~json
{
  "requestId": "35072f66-e937-46d4-9f00-ef28583b4001",
  "kind": "FLASH", "title": "音箱午间秒杀", "quota": 100,
  "startAt": "2026-12-25T04:00:00Z", "endAt": "2026-12-25T04:30:00Z",
  "rule": {"productId": "21", "skuId": "31", "saleCent": 15900}
}
~~~

满减券创建沿用上述公共字段，换新 requestId、kind=COUPON、标题、总量及领取时间，规则为：

~~~json
{"thresholdCent": 20000, "reductionCent": 3000, "useUntil": "2027-01-07T15:00:00Z"}
~~~

## [Mall](mall.openapi.yaml) · /api/mall/marketing

| 方法和相对路径 | 关键数据与行为 |
| --- | --- |
| GET /campaigns、GET /campaigns/{campaignId} | 允许匿名，列表必传 kind，可选 cursor，秒杀支持 skuId 筛选。详情保留已结束或停止的历史状态。available 仅代表存在剩余名额，能否申请还需 LIVE |
| POST /campaigns/{campaignId}/claim | 仅本人，无正文。首次受理 202，重复 200。QUEUED 时不可结算，GRANTED 带 benefitId，FAILED 带 reason。拒收不创建领取记录 |
| GET /campaigns/{campaignId}/claim、GET /claims | 本人按活动恢复或分页查看历史申请。无须在 URL 携带用户编号 |
| GET /benefits、GET /benefits/{benefitId} | 本人按 kind 选看权益。LOCKED 和 USED 返回本人绑定单号。详情返回冻结规则、版本与有效期，不能据此绕开最终锁定 |

同一活动的 POST 不接收身份、价格和客户端时钟。UTC 时间不在领取区间返回 NOT_STARTED / ENDED，已满 SOLD_OUT，准备中 MARKETING_UNAVAILABLE，受理未判明 CLAIM_UNKNOWN。未知只查本人记录，无法判定时保留查询入口。所有游标取自上一页 nextCursor，null 为末页。列表不混入管理字段和他人数据。

## 订单扩展

~~~json
{"source":"DIRECT","productId":"21","skuId":"31","quantity":1,"addressId":"9","addressVersion":"2","benefitId":"dc1f1e6c-c767-4e62-9574-3eb0572aa794"}
~~~

- POST /api/mall/order-previews 的两种来源增可选 benefitId，不选则省略。券选择器基于首次无券预览小计和本人券规则展示门槛，仅在服务器重新试算完成后允许提交。秒杀预览强制 DIRECT 且单件。BENEFIT_INVALID、BENEFIT_LOCKED、THRESHOLD_NOT_MET 或 PRICE_CHANGED 均须回到确认页，不能自动改价。
- 上例成功时 subtotalCent=22900、freightCent=0、discountCent=7000、amountCent=15900；promotion 带 benefitId、kind、title、expiresAt。POST /api/mall/orders 仍只交 previewId。领取的 202 与订单的 202 是不同受理结果，绝不据此显示付款成功。
- GET /api/mall/orders/{orderNo} 和 GET /api/admin/orders/{orderNo} 的 promotion 包含类型、标题、小计、优惠、权益处理状态、review。Mall 另带本人 benefitId，Admin 仅带 campaignId。无权益省略该对象。amountCent 为实付口径，明细保持商品原价。订单列表继续使用原摘要。关闭原因增加 BENEFIT_REJECTED，严格客户端先适配；既有查单与查支付权限不变。
