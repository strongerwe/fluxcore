# 2026-12-30 · 订单交易与履约功能回归

基于开发分支 `a2587721` 和已验收的[订单履约 v1](../../../openspec/changes/archive/2026-12-30-add-order-fulfillment/review.md)，补测实际商品下单、库存回执、模拟付款、主动取消与发货签收。范围为普通商品直接购买。测试商品单价 20 元，每单 1 件，起始实物库存 10 件，预占 0 件。

## 隔离环境与操作

- 使用专用 MySQL 8.4、RocketMQ 5.3.2 和独立端口的 Gateway、Auth、User、Product、Inventory、Order、Payment。Order 从空库执行 V1–V5。仅预置合成买家、员工、地址、商品和库存，订单和支付记录由应用产生。未连接日常交易库。
- 本机用 `mvn -q -f .fluxcore/fulfillment13/copy/pom.xml -pl fluxcore-product,fluxcore-inventory,fluxcore-payment,fluxcore-order,fluxcore-user,fluxcore-gateway -am package -DskipTests` 构建端口替换副本，浏览器通过 8173 和 8174 访问两端。测试使用 Chrome 和 Playwright。以下本机脚本位于忽略目录 `.fluxcore/fulfillment13/p1`，环境和凭据未纳入仓库。
- `node order.cjs pay cancel` 从商城首页进入全部商品、商品详情、立即购买，选择默认地址并提交。等到库存已预占，先打开操作窗口按 Esc 退出，再确认。桌面宽 1360 像素执行支付，手机宽 375 像素执行主动取消。刷新后再次断言结果。
- `node ship.cjs` 沿用[履约脚本](../../../scripts/check-fulfillment.cjs)，调整只读员工检查到发货前，避免唯一待发货单签收后列表为空。按已支付订单号从工作台进入交易中心发货管理，验证发货草稿保留、商城个人中心进入我的订单、待收货、取消确认弹窗、本人签收、返回保留筛选和后台重查。
- 通过 `audit.sql` 按订单号关联 trade_order、reservation、payment_ledger，按订单主键关联 order_fulfillment。结合 stock_movement 和三个服务的发送记录、消息冲突表核账。以下只列测试订单号末八位。

## 履约开启

| 订单 | 浏览器与接口 | 持久化结果 |
| --- | --- | --- |
| E8802B9C | 预览 200、下单 202、模拟支付 202、发货 201、本人签收 200。双端显示已完成 | PAID / SUCCEEDED / CONFIRMED，流水 2000 分，发货员工 1、签收买家 13 |
| E6270897 | 预览 200、下单 202、主动取消 202，刷新后已主动取消 | CLOSED / USER_CANCELLED / RELEASED，支付状态 NONE，无入账、无履约记录 |

库存流水依次为预占、确认、预占、释放。发货前后实物库存均为 9，预占均为 0。订单、库存和支付分别有 5、4、1 条发送记录，全部 SENT，三方消息冲突均为 0。订单库存核对与权益核对标志均为 0。

## 保留 V5，关闭履约

仅在隔离副本撤下三个服务的 `fulfillment-local` 和双端 `VITE_FULFILLMENT_LOCAL`，再次执行 `node off.cjs pay cancel`。商城我的订单隐藏待发货、待收货筛选，后台工作台不显示发货管理。两笔新订单预览均为 200，下单与对应的支付或取消请求均为 202。

| 订单 | 结果 |
| --- | --- |
| 9F2B84A7 | 已支付，库存确认，支付流水 2000 分，无发货记录 |
| EEAFAABA | 主动取消，库存释放，无支付流水和发货记录 |

累计 4 笔订单，2 笔模拟入账共 4000 分，2 笔主动取消。实物库存 8，预占 0，库存版本 9。订单、库存、支付发送记录分别为 10、8、2 条，均为 SENT。三个冲突表均为空。首轮签收记录仍存在，未重复扣减库存。

## 验证边界

本次为普通商品直接购买功能测试，未覆盖购物车、营销权益、ES 搜索、真实物流或性能压测。两轮隔离 Gateway 均记录 Netty 无法加载 macOS 原生 DNS 解析器并回退系统默认解析器。本次使用回环地址，未观察到请求失败，域名解析场景未验证。未修改业务代码或日常开关，无需回滚日常服务。隔离环境的订单数据保留在专用测试库。
