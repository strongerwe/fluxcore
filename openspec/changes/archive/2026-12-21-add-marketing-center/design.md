# P2 营销中心、秒杀与优惠券 · 联合评审 v1

**待确认，尚未实施。** 买家可以从首页抢到单件秒杀资格，或领取用于普通订单的满减券。运营从第四个顶部中心发布活动、核对名额。「排队中」「已获资格」「库存已预占」分别由受理记录、已发权益和库存回执证明。

[范围](proposal.md) · [双端页面与交互](frontend-design.md) · [接口速查](api.md) · [后台 API](admin.openapi.yaml) · [商城 API](mall.openapi.yaml) · [数据设计](database-design.md) · [消息与恢复](messaging.md)

## 需求与现状

依据 [路线图第 4 周](../../../../ROADMAP.md)、[架构](../../../../ARCHITECTURE.md)、[双端规范](../../../../doc/api/README.md) 和 [交易验证](../2026-12-21-verify-trade-reliability/review.md)。P1 只验证低并发正确性。当前 [Marketing](../../../../fluxcore-marketing/src/main/resources/application.yaml) 仅有启动配置。[后台](../../../../fluxcore-admin/src/views/adminNavigation.ts) 已有管理、商品、交易三个中心。[OrderStore](../../../../fluxcore-order/src/main/java/io/fluxcore/order/OrderStore.java) 的预览有效期 5 分钟，优惠固定为零；[OrderMessages](../../../../fluxcore-order/src/main/java/io/fluxcore/order/OrderMessages.java) 依库存回执推进，支付窗口 15 分钟。需要增加权益裁决。

## 方案与取舍

| 决策 | v1 建议及代价 |
| --- | --- |
| 秒杀 | 一场一个在线 SKU，一人一次、一件，固定价须低于当前商品价。从发放成功起 5 分钟内可用，领取窗口结束不截断资格。领取不要求地址，成功后由买家确认下单。与普通单共享实物，普通单可能先买走。若要求抢到必有货，需另评专属库存及回收 |
| 优惠券 | 一活动一批固定门槛、固定面额的全场券，从发放到指定时刻有效。普通直购和购物车已选商品可用，不含运费。默认不用，一单至多一张，不叠加秒杀。不做分摊退款、转赠或自动选券 |
| 发放量 | 按累计发放控制。取消或未付超时解锁本人原权益，仍有效可重用，过期作废，不增加活动名额 |
| 并发 | Redis Lua 过滤重复及超额请求，MySQL 事务最终限额，提交后才返回 202，MQ 异步发放。单活动受理行可能成为热点，换取断电后仍能查到已受理凭据 |
| 交易 | 不新增订单来源。秒杀用 DIRECT，券用 DIRECT 或 CART。并行锁权益与预占库存，两者成功才开放支付。继续使用原预览、下单、取消与模拟支付入口，无优惠时跳过营销调用。取消返券不重置购物车版本，原版本仍指向原单 |

~~~mermaid
flowchart LR
    A[Admin 营销中心] --> G[Gateway]
    B[Mall 活动与权益] --> G
    G --> M[Marketing 18087]
    G --> O[Order 18085]
    M --> U[User 身份与权限]
    M --> R[Redis 准入]
    M --> D[(营销库及 Outbox)]
    D --> Q[RocketMQ]
    Q --> M
    O -->|读取本人权益| M
    O <-->|锁定与终态命令及回执| Q
    Q <--> I[Inventory]
    Q <--> P[Payment]
~~~

## 联合评审范围

| 使用者 | 入口与页面 | 行为边界 |
| --- | --- | --- |
| 运营 | 工作台 → 营销中心 → 秒杀活动 / 优惠券 → 草稿、发布、进度及停止发放 | 只看全站活动汇总，无个人名单。交易核对仍需独立权限 |
| 买家 | 首页 → 限时秒杀 / 领券中心 → 排队结果 → 我的权益 → 确认订单 → 模拟付款 | 登录只回到原页。只允许本人使用。保留购物车与原直购 |
| Auth、原中心 | 原登录、退出、商品选择、交易核对 | 不增加登录表单。详见[页面示意](frontend-design.md) |

## 接口、事件与故障处理

- Admin 的 /api/admin/marketing/** 仅限 admin.access。User 在 marketing-local 下对在职员工按 FLUXCORE_MARKETING_READERS 授予 marketing:read。写需 ADMIN、读权、FLUXCORE_MARKETING_WRITERS 中的员工 ID 和 product:read。名单默认空。读写点追加到 /api/admin/me 的 permissions，不靠角色自动授权。取得写锁后再次复核当前权限，失败回滚。
- Mall 的 /api/mall/marketing 下仅已发布活动列表与活动详情 GET 允许匿名，不带个人状态，草稿 404。携带令牌时即使公开读也要验证买家身份。其余要求 mall.access。Gateway 按方法和完整路径登记，Marketing 分端入口重新验令牌、受众、当前身份和归属，拒绝伪造身份头。Order 只为优惠单向固定回环 Marketing 本人权益 GET 转发原买家令牌，拒绝重定向和外部目标，令牌不落库、不入消息。
- Marketing 发布秒杀前查 Product 公开详情与库存可用提示，非在线、价格无效、无库存或不可查即阻止发布。现有公开可用提示只给状态，不能推算可售件数。商品后续下架或改价由预览和提交重新判定。
- 活动写由浏览器生成 UUID requestId，重复同内容返回原结果，异参 409，超时按同键核对。领取用本人和活动天然幂等。400 非法字段，401 登录失效或错端，403 缺权，404 不存在或非本人，409 版本、时间、权益或余量冲突，429 频控，503 依赖异常或受理未知。按 code 分流，携带 TraceId 和 no-store，禁止自动重发写请求。
- 预览与提交均核对整车版本、地址、价格及本人权益，变化 409。只传 benefitId，不接受客户端金额。小计取原价行合计；秒杀优惠为原价减活动价，满减按小计判定。应付 = 小计 + 运费 − 优惠，人民币分，整数检查溢出。保留显式零元模拟支付。锁定前过期由营销拒绝，锁定后按订单付款期限处理。详见[消息契约](messaging.md)。

## 数据库影响

在原 MySQL 8.4 上新增独立 fluxcore_marketing，Order 追加 V3，不改库存和支付表。见[字段、索引、迁移与回退](database-design.md)。JDK 25、MyBatis-Plus、Spring Data Redis/Lettuce、RocketMQ 5.x 沿用工程基线，真实集成待验证。

## 验收场景

| AC 与规格 | 证据要求 |
| --- | --- |
| [101～104](specs/marketing-campaigns/spec.md) 和 [001～005](specs/web-applications/spec.md) | 创建→发布→停止。固定时钟测边界，验证桌面及手机实际入口、进度与空态 |
| [105](specs/admin-access/spec.md) | 网关及直连验证管理员、只读、撤权、停用、买家及匿名，锁等待撤权无写入 |
| [106～109](specs/marketing-claims/spec.md) | 隔离真 Redis、MySQL、MQ。每类逐级升至 1000 人竞争 100 份，统计并发、受理、发放、剩余、拒绝、P95、最老积压和恢复耗时。健康无故障场次须发完且不超发 |
| [110～114](specs/order-checkout/spec.md) | 同券双下单、普通单争最后一件、乱序、超时、晚到、降级。按订单号和事件号比对权益、库存及支付，无重复核销或错误释放 |

## 发布、验证与回滚

先部署兼容读端和默认关闭的开关，再迁移、配置 ACL、启动消费者及后台，最后开放写入口。Java 运行大括号检查及 Maven verify，双端按页面文档回归。退场先关发布与领取，已发权益保留至自然到期，再关闭新营销预览和提交。紧急止写保留凭据并人工核对受影响权益。原单读、发放、补偿、付款、核销和对账继续至无在途，保留表和主题，禁止旧版本覆盖新状态。

## 待确认事项

建议统一确认四项：① 单件限时资格，普通库存共享；② 全场满减、不叠加，取消按原有效期归还；③ 顶部营销中心，独立读写名单，不默认授权；④ 独立营销库、Order V3、Redis 原子准入、三个新消息主题和双回执。首版较单纯抢购和发券增加核销、补偿与对账，建议确认后先验证发放，再接交易，最后做故障和压力验收。未确认不建任务或迁移。
