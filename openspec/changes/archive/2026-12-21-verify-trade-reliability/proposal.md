## Why

执行 12 月 21 日 P1，验证已验收的交易流程在持续并发、消费重试耗尽与网络异常下仍可核对。后台共用订单卡保留早期占位语，可能与已支付状态矛盾。

## What Changes

在一次性库和专用 Broker 验证交易、死信重放与逐单对账。对照已验收的页面移除过时占位语，补充双入口回归。保留业务状态和查询权限，不新增业务功能。

## Capabilities

沿用 order-checkout、simulated-payment 和 inventory-management 已有行为。仅纠正实现偏差，未变更业务规格。

## Impact

测试覆盖 Mall、Admin、订单、支付、库存。产品变更限 Admin 订单卡文案。无运行依赖、API、数据迁移及权限调整。
