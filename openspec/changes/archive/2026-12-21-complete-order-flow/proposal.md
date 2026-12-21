## Why

按 [ROADMAP 第 3 周](../../../../ROADMAP.md) 和本次联合设计要求，补齐待支付后的两条路径。[订单 V1](../2026-12-20-add-order-checkout/review.md) 已验收预占与超时释放。当前 Payment 仅有健康检查，买家不能主动取消或模拟付款，运营无法区分到账与库存扣减。

## What Changes

- 买家从订单详情取消或确认模拟支付，断网后按原单核对。运营按单号核对支付流水、库存结果及异常。
- 在隔离环境证明同单并发不重复记账，关闭与确认互斥，晚到支付可追溯。见[联合设计](design.md)。
- 不接真实资金、退款执行、履约、后台改价、人工重放或批量导出。
- **BREAKING** 旧前端的封闭状态枚举及旧消费者不能处理新增状态和消息。先升级读端与消息消费者，最后启用入口。已关闭订单不回填支付。

## Capabilities

### New Capabilities

- `simulated-payment` 仅本地的模拟支付单、回调去重、支付核对及权限。

### Modified Capabilities

- [order-checkout](../../../specs/order-checkout/spec.md) 新增主动取消、支付裁决及双端状态展示，保留原结算与查询场景。
- [inventory-management](../../../specs/inventory-management/spec.md) 将已有确认能力接入订单消息，校验扣减和释放互斥。

## Impact

涉及 Mall、Admin、Gateway、Order、Inventory、Payment、User 和本地数据库及消息授权。Auth 沿用双端协议。新增独立支付库、消息主题和查询权限均为待批准方案，使用现有 MySQL 与 RocketMQ。设计期间不执行迁移或变更授权。
