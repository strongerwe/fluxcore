## Why

用户要求将 [第 4 周计划](../../../../ROADMAP.md) 的营销中心、秒杀和优惠券放在一次前后端评审中。当前 [Marketing](../../../../fluxcore-marketing/src/main/resources/application.yaml) 仅有 18087 健康检查，现有订单已支持直购、整车预览、异步预占、取消和模拟支付。需要补齐活动配置、并发领取、结果恢复及用券交易。

## What Changes

- 后台新增顶部营销中心，运营能配置、发布、停止发放并观察两类活动，区分处理中、已发放、未发放和剩余名额。
- 商城提供秒杀专区、领券中心、我的权益和本人排队记录。一次抢购获得单件购买资格；满减券可用于普通直购和购物车。订单按服务端报价，明确展示锁定、核销、归还与异常。
- Redis 限制进入队列的请求，MySQL 约束实际发放，沿用 RocketMQ、Outbox 和订单 Saga。普通订单路径保持原状。
- 不含真实支付、退款、拼团、自动选最优券、专仓、券转赠和人工修改流水。新增响应字段和权限枚举需要先升级严格解码的读端，开关默认关闭。

## Capabilities

### New Capabilities

- marketing-campaigns：活动、授权、双端入口及运营核对。
- marketing-claims：并发抢资格、领券、查询和恢复。

### Modified Capabilities

- order-checkout：营销报价、权益与库存的双重确认、结束与对账。
- admin-access：按员工授权读写营销中心。
- web-applications：修订仅有两个中心的导航验收条件，保留交易中心。

## Impact

影响 Marketing、Order、User、Gateway、Admin、Mall 及共享路由校验。拟新建 fluxcore_marketing，扩展 fluxcore_order。使用既有 MySQL、Redis、RocketMQ，不变更 Auth 协议，不授予跨库权限。Product、Inventory、Payment、Cart 复用现有能力。设计待评审，未实施。
