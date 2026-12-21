# 资格发放与订单协作 v1

## 受理与发放 · AC-101、102、106～109

1. **权威时间与身份。** 以 User 验证得到的买家 ID 以及营销库 UTC 时钟为准。先按活动与本人恢复已有受理（读缓存命中须核对持久事实，未命中可先过准入再按唯一键取原记录；已满或窗口结束仍先恢复本人记录），同一活动终身一个领取结果。首次请求通过限流后才进入准入。建议每主体每活动每秒 2 次、每 IP 每秒 50 次写，超限 429 含 Retry-After；结果查询单独限流，不以 IP 作为一人一份依据。性能实验记录限流参数和 429，分离健康容量与过载拒绝。
2. **预热。** 发布事务写不可变规则并记录待初始化。预热器在锁内切换为 REBUILDING、增加 epoch，提交后按数据库剩余量建新键，再按 epoch 条件切为 READY。只有 READY 且在 [startAt,endAt) 内允许受理。读模型把 READY 与窗口组合为 SCHEDULED、LIVE，未准备显示 PREPARING，STOPPED 优先，截止后 ENDED。提前停止不可重启，仅停止新发放。旧请求仍可查。
3. **Redis 预扣。** 同一活动哈希槽的 mk:{活动ID}:epoch:quota、owners 和 pending，分别保存可准入数、买家→随机令牌、令牌→开始时间有序集。Lua 同次检查键存在、窗口、主体占位与余量，再减一并写令牌。用户信息取服务端，客户端无权传剩余数。已有令牌先查本人的 SQL 记录，尚未提交返回 503 CLAIM_UNKNOWN，按本人查询；禁止自旋抢占。键到活动结束后留 24 小时，未结清时先核对 SQL。Redis 不保存可兑换的唯一凭证。
4. **持久受理。** 短事务锁活动行，复核 epoch、状态、时间、已受理唯一键及 issued+queued < quota。增加 queued、插入 QUEUED 领取和 GrantBenefit Outbox 原子提交，再返回 202。唯一键冲突整笔回滚并取原记录。只在确定回滚时以 Lua 比较同一代和令牌后返还一次；未知提交不得盲加。预扣见零时按库核对，真耗尽 409 SOLD_OUT，仍有余额且存在在途预扣则 503 CLAIM_UNKNOWN，不能误报售罄。
5. **发放。** MQ 消费锁活动再锁领取，校验 eventId、claimId、买家和活动绑定，Inbox、生成权益、QUEUED → GRANTED、queued−1、issued+1 同事务。发放后无需再扣 Redis。秒杀自发放起 5 分钟有效，券到 useUntil；若积压至券过期，明确 FAILED / COUPON_EXPIRED、queued−1，不计入已发，不允许再领该过期活动。技术失败不直接判业务失败。延迟发放不延长券期，已受理不因手动停止被撤销。
6. **预扣丢失与重建。** 成功提交清 pending，保留 owners；清理失败按数据库确认。超过 30 秒的悬挂令牌、键缺失、Redis 重启或计数漂移触发按活动暂停准入及重建。切代时与受理共用行锁，旧代提交必被拒绝，旧代补偿不能操作新键。以 quota−issued−queued 和已受理主体重建，重建期间的发放保持二者之和不变，过期失败时活动已截止。完成前复核窗口和总数，停止发放不能被重建覆盖。Redis 不可用只拒绝新领取，历史查询、已领使用和处理中的发放仍以 MySQL 为准。不得用 Redis 值反写数据库。

## 消息拓扑与可靠性

沿用 EventEnvelope 的 eventId、eventType、aggregateId、aggregateVersion、occurredAt、traceId、schemaVersion=1、payload。下列为拟新增主题。每组单独最小 ACL，含相应重试主题；不得给浏览器、其他服务或普通运维账户发布权限。

| 主题 | 发布 → 消费组 | 事件及载荷 |
| --- | --- | --- |
| fc_marketing_grant_v1 | Marketing → fc_marketing_grant_v1_c | GrantBenefit，aggregateId=claimId，载荷 claimId、campaignId、customerId |
| fc_order_benefit_cmd_v1 | Order → fc_marketing_order_v1 | HoldBenefit 携带 orderNo、benefitId、customerId、campaignId、规则版本、source、skuId 与 quantity（仅单件直购）、subtotalCent、discountCent、amountCent、holdUntil。ReleaseBenefit 或 RedeemBenefit 携带相同归属、orderNo、benefitId 和原 holdCommandId |
| fc_benefit_order_result_v1 | Marketing → fc_order_benefit_v1 | BenefitHeld、BenefitRejected、BenefitReleased、BenefitRedeemed。携带 orderNo、benefitId、commandId、holdCommandId、结果、原因、锁版本和金额摘要；拒绝或提前释放无锁时版本为 0 |

后两条以订单号为 aggregateId，版本是各自来源的业务版本，不沿用库存版本游标。只接受白名单类型、规范 ID 与一致的业务摘要；不得发送收货信息、密码或令牌。每条命令 eventId 即 commandId。消息至少一次，重复同内容返回已有处理证据，同 ID 异内容或错误归属持久隔离并告警。按本地状态、关联原命令和版本处理乱序，不能假设同主题有序。

复用 [ReliableChannel](../../../../fluxcore-reliable-message-starter/src/main/java/io/fluxcore/reliable/ReliableChannel.java) 的投递语义，需扩展主题和存储映射，避免新消息被旧发送器抢走。发送和业务处理区分重试：发送上限 6 次，消费首次加 5 次重试，耗尽后分别标 DEAD 或进 DLQ。按活动、单号、事件及 TraceId 定位，核对原始载荷、业务状态与 Inbox，先解除故障，再按原 ID 单条重放并复核。不得把未知结果当失败返还，不提供运营端重放按钮。

## 订单双回执 · AC-110～114

~~~mermaid
sequenceDiagram
    participant B as 买家
    participant O as Order
    participant M as Marketing
    participant I as Inventory
    participant P as Payment
    B->>O: 预览及提交 previewId
    O->>M: 查询本人权益并重新核价
    O-->>B: 订单和两条 Outbox 已提交，202
    par 独立命令
        O-->>M: HoldBenefit
        M-->>O: 锁定或拒绝
    and
        O-->>I: ReserveInventory
        I-->>O: 预占或拒绝
    end
    alt 两者成功且未超时
        O-->>B: 待支付，15 分钟
        B->>O: 确认模拟支付
        O-->>P: 原有支付流程，按实付
        P-->>O: 支付结果
        O-->>I: 裁决成功后确认库存
        O-->>M: 同事务发出核销
    else 拒绝、取消或超时
        O-->>I: 释放或确认拒绝
        O-->>M: 解除本单锁或记录提前释放
    end
~~~

- 预览不改权益，过期取原 5 分钟与权益到期较早者。提交仅接受 previewId；先恢复本人原单，再回查有效权益、商品和地址。订单、原价明细、优惠快照、预览消耗和两条命令同事务。已有购物车版本去重继续生效。不同预览同时提交可各有创建中订单，营销域锁权益行后至多一个持有者。若普通单与优惠单重放同车版本，返回 CART_ALREADY_ORDERED 和 relatedOrderNo，提示核对原单，不补改金额。即使旧单关闭，归还的是尚有效的权益，原购物车版本仍已消费；不得暗改购物车版本。买家主动调整后再预览或重新直购。
- 以订单行锁串行推进。库存和权益的任意回执先到只记本侧结果，第二个到达时重新读库时间。仅 CREATING 且两者成功、当前时间早于创建截止（原 60 秒）才开始 15 分钟付款。权益锁定本身要求营销库当前时间早于权益到期和 holdUntil。锁定后不靠 TTL 自动解锁。只要已按时锁定，不因活动结束或权益随后过期拒绝付款。
- 任一拒绝或创建超时转 CLOSING。库存拒绝和营销拒绝各自只证明本侧无需释放；成功或未知的侧发释放命令。未锁前先收到释放时写该订单的释放终态，迟到 Hold 不得再锁。收到双方释放或拒绝才 CLOSED。原主动取消、支付中取消与超时路径都走同一补偿规则。第一项关闭原因固定，迟到成功不重开。
- Marketing 按 orderNo 唯一登记绑定，权益只能由相同订单和 holdCommandId 解除或核销。原权益释放后可被新订单锁定，旧释放重放只返回旧结果。已核销不能释放。订单先锁定 PAID 才能原子发 ConfirmInventory 和 RedeemBenefit；终态回执独立更新，超 60 秒仍缺失展示待核对，禁止逆转到账。关闭后到账沿用 REVIEW，不再发核销。无权益的历史与新单维持原判断。
- 故障演练分别切断 Redis、Broker、发放事务、锁定回执和终态回执。记录队列最老年龄、失败和死信数、核销缺口。只读比对每活动 queued+issued≤quota、issued=累计权益、每人每活动≤1、已付优惠单各有一个核销与扣减、已关闭订单无残留锁。核销失败必须有独立告警与追踪依据。
