## Why

承接[路线图第 3 周](../../../../ROADMAP.md)的普通交易。Mall 已有地址簿和购物车，Order 只有启动类，Inventory 有本地预占和结果落库能力。消费者仍无法确认应付金额、可靠提交和找回结果，运营也无法按单复核。

## What Changes

- v1 建议接通购物车结算与单款立即购买、订单确认、本人订单及状态、Admin 按单只读复核。服务端重新核价，同一提交只创建一单，库存异步全成功或全失败，超时释放。
- 不含支付、退款、主动取消、营销运费规则、履约、搜索投影或历史消息补发。成功后的购物车处理见[决策清单](design.md#待确认事项)。
- 新增接口和独立开关，默认关闭。仅增表，不改已有请求字段，无破坏性修改。

## Capabilities

### New Capabilities

- `order-checkout` 面向消费者与运营的试算、创建、查询和预占协调。

### Modified Capabilities

无。复用 inventory-management 原有预占裁决与释放语义，消息接入由本能力约束。

## Impact

Mall、Admin、Gateway、User 权限、Order、Inventory、可靠消息组件。沿用现有 MySQL 与 RocketMQ，拟新增订单库及库存投递表。Cart、Product、地址、Auth 沿用已有契约。全部为待评审设计。
