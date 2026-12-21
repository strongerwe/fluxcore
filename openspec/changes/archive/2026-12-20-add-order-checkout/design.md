# 订单确认与下单 · v1 联合评审

**待确认**　从购物车或商品详情进入确认页。用户核对地址、商品和应付金额，提交后先看「正在确认库存」，预占成功才显示「待支付」。运营可用同一订单号核对。首版止于待支付及到期释放。

[提案](proposal.md) · [11 个验收场景](specs/order-checkout/spec.md) · [双端页面与交互](frontend-design.md) · [商城接口](mall.openapi.yaml) · [后台接口](admin.openapi.yaml) · [数据库](database-design.md) · [消息与恢复](messaging.md)

## 需求与现状

承接[架构](../../../../ARCHITECTURE.md)和[路线图](../../../../ROADMAP.md)第 3 周的第一段。Order 18085 目前仅有 OrderApplication。已核对[购物车](../2026-12-21-introduce-cart/mall.openapi.yaml)、[地址](../2026-12-21-add-mall-addresses/mall.openapi.yaml)、[库存契约](../2026-12-19-add-inventory-management/mall.openapi.yaml)、ReservationService 与 Ledger。前两项尚待用户验收，实施前按实际契约复核。库存提示只能说明是否有货，无法承诺购买数量。现有 Starter 只有基础依赖，可靠投递需要补齐。

## 联合评审范围

| 端 | 入口与交付 | 边界 |
| --- | --- | --- |
| Mall | 首页 → 购物袋 → 去结算，或商品详情 → 立即购买 → 确认订单 → 结果详情。昵称 → 我的订单 | 本人，明确提交一次。展示预占进度与待支付，暂不提供支付按钮 |
| Admin | 工作台 → 交易中心 → 订单查询 → 按号核对 | 独立 order:read，只读商品、金额、预占和关闭原因，不返回收件资料 |
| Auth | 既有商城、员工登录页 | 无新页面或授权域，登录回跳禁止自动提交 |

## 方案与取舍

```mermaid
sequenceDiagram
  actor B as 消费者
  participant M as Mall
  participant O as Gateway / Order
  participant R as User、Cart、Product、Inventory
  participant Q as RocketMQ
  participant I as Inventory
  B->>M: 选择地址和购买内容
  M->>O: POST /order-previews
  O->>R: 核实本人、商品当前价和可售提示
  O-->>M: 确认号、快照、合计、有效期
  B->>M: 提交订单
  M->>O: POST /orders 仅携带确认号
  O->>R: 再次核对来源、地址、价格、可售性
  O->>O: 同事务保存订单、明细和预占命令
  O-->>M: 202 订单号，正在确认库存
  O->>Q: ReserveInventory
  Q->>I: 整单预占
  I->>Q: InventoryReserved / InventoryRejected
  Q->>O: 更新订单状态
  M->>O: GET /orders/{orderNo}
  O-->>M: 待支付或已关闭
```

1. **确认页**。前端先取本人地址簿，优先默认地址。无地址先引导新增。CART 只传整车版本，Order 从本人整车取所有 selected 行，任一失效或不可查均阻断。DIRECT 只接受一组 productId、skuId、quantity。两种来源互斥。服务端取本人地址 ID 和地址簿版本核对。只接受 1–20 个不同 SKU，各 1–99 件。
2. **核价**。CART 使用 Cart 实时读取的 Product 结果，忽略车内参考合计，DIRECT 读公开商品详情。逐款查询公开 availability，IN_STOCK 才继续，SOLD_OUT、UNAVAILABLE、404 和 UNKNOWN 分开提示。整数分按单价乘数量再求和，Java long 检查溢出。运费、优惠均 0，允许目录中的零元价格，无自动支付。只在所有校验通过后生成随机 UUID 确认号，5 分钟有效。预览不冻结库存。
3. **提交**。先校验主体和确认号归属，已成单直接返回原单，优先于过期检查。未成单在事务外重新获取上述数据，比较规范化快照（SKU 排序、规格键排序、名称、价格、数量、地址及两个来源版本），变化则 409，前端保留旧值供核对，必须重新预览再点击。依赖超时 503。采用最后一次成功读取的价格，校验到落库间存在短窗口，不跨服务加锁，不承诺全局同时快照。
4. **落单**。最后复核本人，再短事务锁确认行，重查归属、已消费、数据库时间与有效期。原子写订单、快照、预占命令及确认号关联。唯一键冲突回滚后查胜方。同一确认号返回原单，另一确认号命中同一买家同一车版本则 409 CART_ALREADY_ORDERED 并返回本人原单号。依赖复查失败时也先查是否已并发成单。直接购买按确认号去重，不同确认号代表独立购买意图。
5. **车内商品**。v1 不自动删除或取消勾选，避免覆盖用户后续改量。已下单的版本在预览和提交时都返回原单入口，即使订单关闭也不复用。再次购买需重新选择产生新版本，或明确从详情立即购买。代价是购物车仍保留原行，结果页明确说明。自动清理需另评版本条件及失败补偿。
6. **异步收敛**。与同步预占相比，MQ 中断时仍可受理并凭单查询，代价是中间态及超时对账。首版用 MySQL 做本人分页和运营精确查询，避免投影延迟影响下单判断。

## 接口、事件与故障处理

Gateway 只转发附件所列方法和精确路径到本机 Order。两层校验对应 issuer、audience、scope 和主体，拒绝外部身份头。Order 只向固定 User 18082 的 /api/mall/me、/api/mall/addresses 或 /api/admin/me 以及 Cart 18088 的 /api/mall/cart 转发对应本人凭据，不跟随重定向。Product 18083 和 Inventory 18084 公开读不带令牌。调用传递 TraceId，建议单次最多 2 秒，整体 6 秒，每次请求最多 4 路并发，禁自动重试写入。身份不可核验拒绝访问。

商城所有查询含 customer_id 过滤，包括确认号查结果及分页。Admin 由 User 在 order-local 下对显式授权的在职员工 ID 返回 order:read，默认空名单，ADMIN 和 READ_ONLY 均不自动获权。Order 每次复核，按当前单租户授权范围精确查单，记录员工 ID、订单号、结果和 TraceId。两端错误 data=null，已下单冲突额外提供 relatedOrderNo。统一 no-store，不记录令牌、地址、请求正文或报价全文。

| 当前状态 | 事件或数据库时间 | 目标与用户看到的结果 |
| --- | --- | --- |
| CREATING | 截止前收到 Reserved | PENDING_PAYMENT，开始 15 分钟倒计时 |
| CREATING | 收到 Rejected | CLOSED，库存不足或未建账，未扣款 |
| CREATING / PENDING_PAYMENT | 创建达 60 秒或待支付到期 | CLOSING，原子写 ReleaseInventory，禁止继续交易 |
| CLOSING | 迟到 Reserved | 记录预占事实，继续等释放，不延长期限 |
| CLOSING | Released 或 Rejected | CLOSED，保留超时原因 |
| CLOSED | 重复或冲突事件 | 保持终态，冲突隔离核查 |

定时器每 5 秒扫描到期项。回执处理也检查期限，到期即走关闭分支。只有库存证据能结束释放等待。[消息契约](messaging.md)定义顺序、幂等和失败处理。支付接入前不发 Confirm，不模拟实物扣减。

## 数据库影响

[数据库设计](database-design.md)建议新增 fluxcore_order，Inventory 增加独立投递登记，不扫描存量 PENDING。无跨库外键，无地址回填。收货数据仅限本机合成资料，生产化前另审保护和留存。

## 契约核对示例

以地址簿版本 3、地址 7、整车版本 12 为例。以下为示意请求，不包含真实用户数据。ID、版本用字符串，金额与件数用整数。

| 动作 | 请求或关键返回 | 前端处理 |
| --- | --- | --- |
| 购物车试算 | `{"source":"CART","cartVersion":"12","addressId":"7","addressVersion":"3"}` | 读取 /addresses 的 version 作为 addressVersion，整车 version 作为 cartVersion |
| 直购试算 | `{"source":"DIRECT","productId":"8","skuId":"23","quantity":2,"addressId":"7","addressVersion":"3"}` | 取同一次试算的 previewId、expiresAt、lines 和 amountCent，按分格式化 |
| 提交 | `{"previewId":"f2ca0661-20a9-4ef1-a765-e25497afc4de"}` | 只提交确认号，不回传地址明文或单价 |
| 首次受理 | `{"code":"OK","message":"已受理","traceId":"t42","data":{"orderNo":"FC00112233445566778899AABBCCDDEEFF","status":"CREATING"}}` | 用订单号跳转并重查；同号重复提交返回 200 和最新状态 |
| 提交前单价 22900 变 21900 分 | 409 ITEM_CHANGED，重算后合计 43800 分 | 展示 ¥458.00 → ¥438.00，用户再次明确提交新确认号 |
| 同车另一页已提交 | 409 CART_ALREADY_ORDERED，顶层 relatedOrderNo 仅返回本人的原单号 | 默认查看原单，不自动生成第二单 |

## 验收场景

| AC | 操作与预期 | 验证方法 |
| --- | --- | --- |
| 001–003 | 两种来源、无地址、改价、撤销商品、篡改入参均需重新核对 | 真实双买家加后台改价，核对订单及消息行数 |
| 004–005 | 同号并发、同车双页、丢响应及事务失败 | 100 并发屏障、断响应、注入写失败，按来源及确认号查重 |
| 006–008 | 抢最后一件、乱序、到期和消息积压 | 隔离 MySQL 与真实 Broker，检查流水、库存余额、历史消息零投递及重放 |
| 009–011 | 换号、撤权、错端直连、手机和键盘入口 | 两端真实登录逐级点击，核对相同订单号、快照及脱敏字段 |

## 发布、验证与回滚

沿用仓库 JDK 25、Maven BOM、Vue 3、Node 24.22.3、pnpm 11.25.0、MySQL 8.4 和本机 RocketMQ 5.3.2。建议统一 BOM 锁定同版本 rocketmq-client，实施前验证本地可解析性、ACL、JDK 兼容与依赖冲突，未通过不启用。无新增中间件。

先隔离库与专用 Topic，再启 Inventory 消费及结果发布、Order 消费与超时任务、User 权限及 Gateway，最后开放两端。order-local 默认关闭，Order 默认无凭据可启动。验证 mvn verify、九应用启动、双端独立 lint/format:check/typecheck/test:unit/build，及上述 AC。发现重复成单、异常扣量、无入口或越权立即停止新预览与提交，保留读、回执、释放和对账直至清零，再撤路由与开关，保留库表和消息证据。当前仅做设计校验。

## 待确认事项

建议一次确认以下 v1 范围，修改时整份方案同步修订。

1. 同时支持购物车与单款立即购买。报价 5 分钟，变动需重新确认。成功保留购物车，同版本不可重复购买。
2. 新建独立订单库，沿用 RocketMQ，60 秒创建超时、15 分钟待支付超时。首版无支付或主动取消，成功预占最终会到期释放。
3. 新增 Admin 交易中心，只给明确授权的员工按号只读核单，默认无人获权。商城开放本人列表与详情。
