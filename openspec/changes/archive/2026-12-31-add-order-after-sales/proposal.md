## Why

订单履约验收后，用户要求继续 P2，联合设计退款、退货退款、后台审核及库存返还。当前[交易回归](../../../../doc/experiments/2026-12-30/order-fulfillment.md)证明未付款取消释放预占、付款后扣减库存；已付款订单没有逆向流水。[路线图](../../../../ROADMAP.md)及[架构](../../../../ARCHITECTURE.md)原先排除退款，本次申请有限扩展，以下均为待确认设计。

## What Changes

- 目标：普通已支付单按履约事实区分发货前仅退款、签收后退货退款。买家申请，员工审核，必要时寄回验收，原单模拟全额退款，按原扣减回补库存。双端可区分退款到账与库存完成。
- 范围外：真实资金和物流、部分退款、换货、在途拦截、营销权益返还、自动裁决和人工强制改账。
- 兼容：增加独立资源、表和消息，保持原支付流水与履约历史。已有发货写入须识别售后冻结，混用旧写服务有风险，启用前统一升级。

## Capabilities

### New Capabilities

- `order-after-sales`：整单申请、审核、退回、结果协调和归属核验。

### Modified Capabilities

- [order-fulfillment](../../../specs/order-fulfillment/spec.md)：补充冻结、解冻和防重发货条件。
- [simulated-payment](../../../specs/simulated-payment/spec.md)：原支付对应唯一模拟退款。
- [inventory-management](../../../specs/inventory-management/spec.md)：已扣减订单按原明细一次回补。
- [admin-access](../../../specs/admin-access/spec.md)：独立查询、审核、验收授权。
- [web-applications](../../../specs/web-applications/spec.md)：商城订单详情及后台售后工作台、异常恢复。

## Impact

Order 负责售后，User 提供权限，Gateway 分端转发，Payment 与 Inventory 分别记账。复用 MySQL、RocketMQ 和可靠消息组件，增加专用消息路由。Admin 在交易中心内提供售后管理，Mall 在我的订单内发起。Auth、营销、搜索无新增业务写入。设计确认前不创建任务、不修改代码或环境。
