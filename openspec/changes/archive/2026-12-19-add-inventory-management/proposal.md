## Why

Day 2 P1 承接[第 2、3 周规划](../../../../ROADMAP.md)。[商品目录](../../../specs/product-catalog/spec.md)能发布多个 SKU，却无法区分未建账与售罄。运营需要按规格维护库存，消费者需要在选款时看到可信提示，后续订单需要可重放的预占结果。

## What Changes

- 目标为单仓 SKU 建账、人工调整、流水追查、商城详情余量状态，以及按订单整单预占、确认扣减和释放的本地事务验证。
- 不接入真实下单、支付、定时关单或消息投递，不改购物车、商品定价和上架规则。多仓、调拨、缓存和秒杀另议。
- 向后兼容。独立开关，旧 SKU 不回填虚构数量，未建账禁预占。现有商品接口字段不变，新增两端接口。

## Capabilities

### New Capabilities

- inventory-management 提供数量账、流水、预占状态机和公开可售提示。

### Modified Capabilities

- admin-access 在[现有员工授权](../../../specs/admin-access/spec.md)上添加独立库存读写权限和撤权复核。

## Impact

Inventory 独占新 MySQL 库，Inventory 复用 Product 同端详情核验 SKU 并生成公开状态，User 提供权限，Gateway 登记路由。Admin 和 Mall 分端展示。事务内记录 Outbox，订单接入与 RocketMQ 真实投递留给交易阶段。无新中间件。
