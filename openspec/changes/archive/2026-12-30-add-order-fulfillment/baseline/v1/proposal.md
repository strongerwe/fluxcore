## Why

[现行架构](../../../../../../ARCHITECTURE.md)将履约列在交付范围外。根据 2026-12-30 的订单履约规划，拟扩展模拟支付后的整单发货和本人签收。TradeFlow 可先落 PAID，OrderMessages 和 BenefitFlow 分别接收库存与权益回执，单凭已付款无法安全发货。

## What Changes

- 在 Order 内增加整单模拟发货、本人确认收货和两步时间线，保留原交易状态及历史支付查询。
- Admin 新增交易中心发货管理，Mall 我的订单增加履约筛选与操作。开放独立的最小权限，默认关闭。
- 不接真实物流、拆包、改运单、自动签收、退款或售后，不恢复性能实验。新增表和接口，原调用保持兼容，无破坏性变更。

## Capabilities

### New Capabilities

- order-fulfillment：发货资格、整单唯一、收货、只读核对及审计。

### Modified Capabilities

- admin-access：员工履约读写分权与实时撤权。
- web-applications：后台入口、商城订单筛选和操作恢复。

## Impact

Order 独占订单库，User 下发权限，Common、Gateway 与 Order 分端匹配。涉及 Admin、Mall、双端 OpenAPI、授权配置、架构说明及回归。Payment、Inventory、Marketing 保持现有回执，Auth 不改协议。独立于三个暂停中的性能变更。
