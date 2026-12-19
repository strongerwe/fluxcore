# 开发设计 · 库存中心 v1

**2026-12-19 · 待统一确认**　[提案](proposal.md) · [库存规格](specs/inventory-management/spec.md) · [权限规格](specs/admin-access/spec.md) · [页面示意](frontend-design.md) · [数据库](database-design.md) · [Admin API](admin.openapi.yaml) · [Mall API](mall.openapi.yaml)

## 需求与现状

add-inventory-management 承接 [ROADMAP](../../../../ROADMAP.md) 第 2 周库存维护，提前验证第 3 周的库存状态机。当前 [Admin](../../../../doc/api/product-admin.md) 维护 SKU，[Mall](../../../../doc/api/product-mall.md) 只读公开规格，两端均无库存事实。本期交付库存管理、商城提示和可独立测试的本地订单命令处理。真实订单、支付、定时器、消息收发和补偿编排留在交易阶段。

## 验收场景

| AC | 前置及操作 | 预期 | 验证方法 |
| --- | --- | --- | --- |
| AC-001、AC-002 | 草稿建账、重复建账、调减越过预占、旧版本提交 | 无重复账，无负数，版本及流水一致 | 隔离 MySQL 双连接与接口测试 |
| AC-003 | 截断成功响应，查回执、重放或改参 | 一次生效，异参冲突，他人不可查 | 断连与跨员工测试 |
| AC-004、AC-005 | 100 单争 1 件、多款缺货、事件写失败 | 一单成功，无部分预占或孤立事件 | 并发屏障与事务故障注入 |
| AC-006、AC-007 | 确认释放竞争、迟到和重复消息 | 单一终态、无重复流水 | 本地命令排列及对账 |
| AC-008、AC-009 | 下架、切款、断开库存依赖 | 不泄露数量，不显示旧款状态 | 响应字段断言与延迟浏览器测试 |
| AC-010 | 编辑中返回、组合输入框聚焦 | 无误拦、草稿保留、焦点可见 | BUG-001 至 003，见页面稿 |
| AC-011、AC-012 | 跨端、只读、等锁时撤权或超时 | 401/403/503，无写入 | 真实令牌经网关和直连测试 |

## 方案与取舍

沿用根工程 JDK 25、Maven BOM、MyBatis-Plus 和现有 MySQL 8.4，符合[架构](../../../../ARCHITECTURE.md)。未新增组件，未验证本变更运行性能。单仓以 MySQL 行锁和条件更新保证并发一致性，暂不引入 Redis 双写或分布式锁。热点 SKU 会串行，需测锁等待与吞吐。

- Product 管身份、启停、价格和可见性。Inventory 18084 独占实物与预占，按稳定 SKU ID 建账。允许给草稿和停用款盘点，不因此上架。下架不清库存，已占用订单仍能结算或释放。
- Inventory 仅向固定回环 Product 18083 发同端 GET /api/{端}/products/{productId}，从详情核对 SKU 归属。Admin 新写入用管理员本人的同端凭据，Mall 公开读取不传凭据。禁止重定向和任意转发，禁止 Product 反向调用库存。公开查询每次重新检查，额外详情读取接受一次网络开销，后续按实测再优化。
- Order 将来负责下单资格、快照和超时裁决。当前命令只接收可信的本地测试输入，假设已完成资格检查，不开 HTTP 或 MQ 入口。浏览、选款、加购都不占用。

## 接口、事件与故障处理

### 双端边界

按[接口规范](../../../../doc/api/README.md)只登记附件中的 5 个 Admin 和 1 个 Mall 操作，转到 Inventory。Gateway 与 Inventory 独立验签并校验端、受众、主体、客户端、有效期和 scope。匿名仅限商城状态 GET，有凭据则必须验证并查 Mall 本人。User 18082 通过同端 /me 返回当前有效主体及权限，固定回环、不跟随重定向。Admin 启用时 ADMIN 获 inventory:read、inventory:write，READ_ONLY 仅获前者，保留已有商品权限。

后台余额和流水以 SKU ID 查全平台账，回执以当前员工和请求号查。写操作先校验权限与商品归属，进入事务后在获得锁及条件写完成后、提交前再次查 User，主体不一致或依赖不可用回滚。依赖单次超时预算 500 ms，不重试。最后一次复核到提交之间仍有极短撤权窗口。不得记录令牌或信任外部角色头。

响应沿用 ApiResponse，头与正文 TraceId 一致，no-store。ID、版本用正整数字符串且不超 Long 上限。未知、重复字段和非法数量 400 INVALID_ARGUMENT，失效 401 UNAUTHENTICATED，缺权限 403 ACCESS_DENIED。未建账的 Admin 余额和流水 404 STOCK_NOT_INITIALIZED，回执不存在或非本人 404 RECEIPT_NOT_FOUND，商品归属或公开范围不符 404 PRODUCT_NOT_FOUND。冲突 409 STOCK_CONFLICT 或 REQUEST_CONFLICT，依赖超时和锁冲突 503 DEPENDENCY_UNAVAILABLE，意外异常 500 INTERNAL_ERROR。失败 data 为 null。Mall 可用大于零为 IN_STOCK，已建账且可用为零为 SOLD_OUT，未建账为 UNAVAILABLE。

### 数量与幂等

可用 = 实物 − 预占。每次成功变更版本递增、写前后流水，初始版本 1。人工写以员工和 UUID 去重，摘要覆盖操作、双 ID、数量、版本和规范化原因。先验当前权限再查回执，同参返回原快照，异参 409；并发重复由事务内唯一键裁决。冲突和失败不产生成功回执。人工调整以版本相等、调整后实物在预占与上限之间为条件。拒绝浮点、零增量、溢出和空白原因。

本地命令含 commandId、orderId、traceId、类型。Reserve 另带 1–100 行唯一 skuId 和正整件 quantity，拒绝重复 SKU，排序后计算摘要。Confirm、Release 仅按原单全部处理。每订单只允许一次预占尝试，改量或缺货后再次购买必须换订单号。命令摘要排除追踪及传输字段。命令号相同且内容相同返回历史回执；异参隔离并记录冲突追踪。换号重投同一业务动作同样不重复生效，返回原动作结果及当前状态，禁止根据历史预占成功重新打开终态订单。

| 当前状态 | 输入 | 结果与数量变化 |
| --- | --- | --- |
| 无 | Reserve | 锁全量 SKU 后先检查再写。全部可用 ≥ 各自数量则 RESERVED，逐行增加预占。任一不足或未建账则 REJECTED，整单无数量变化 |
| RESERVED | Confirm | CONFIRMED，实物与预占同减原量，可用不变 |
| RESERVED | Release | RELEASED，仅预占减少原量，可用恢复 |
| 无 | Release | 落 RELEASED 防迟到记录，不改数量。迟到 Reserve 返回已关闭 |
| 无 | Confirm | 返回依赖未到，回滚占位，允许同号重试，不推断成功 |
| 任意终态 | 相反终态请求或修改原明细 | 保持终态，返回业务冲突，记录回执与告警。REJECTED 后释放视为已无占用 |

所有更新检查前置状态、预占下限及影响行数。确认与释放竞争时订单头先锁先提交者生效。释放后晚到支付交 Order 对账和退款，库存不自行重占；确认后不能用释放代替退货。库存不自行计时释放。

### 事件与观测

人工建账和调整按 SKU 版本记录 StockInitialized、StockAdjusted。订单按订单头版本记录 InventoryReserved、InventoryRejected、InventoryConfirmed 或 InventoryReleased，每次迁移只写一条。统一 eventId、eventType、aggregateId、aggregateVersion、occurredAt、traceId、schemaVersion=1、payload。人工事件含 SKU 和变化量，订单事件含订单号、命令号、状态、原因码与明细，提前释放明细为空。拒绝与成功均原子记录，重放不重复写。当前只验证 PENDING 落库，不启动发布器。

后续接入前必须先区分演练数据与真实事件，禁止直接发送历史演练记录。投递采用至少一次，消费端按事件 ID 去重并核对聚合版本，缺版本暂挂，有限退避后进死信，人工核对再重放。关注锁等待、冲突率、授权超时、预占账差和待处理事件年龄。无法解释的差异停止相关写入，按订单号和 TraceId 核查，不自动改账。

## 联合评审范围

[双端页面](frontend-design.md)中 Admin 从商品详情进入 SKU 抽屉，读余额与流水、建账及调整；Mall 在规格下展示状态与重试，Auth 页不改。以 10 件预占 4 件再调减 6 件演示售罄，释放后再次查询有货。两个端各自维护字段、测试和权限。旧商品路径不改。

## 数据库影响

[数据库设计](database-design.md)包含 7 张新表、约束、索引和对账方法。仅设计，未执行 SQL。

## 发布、验证与回滚

先隔离库验证，再开启 User 权限、Inventory、Gateway 精确路由，最后启用双端页面。默认关闭，原有启动模式仍可运行。后续运行 mvn -pl fluxcore-inventory,fluxcore-user,fluxcore-gateway,fluxcore-product -am verify、两端构建与浏览器联调，记录环境、SQL 计划和 AC 证据。账差、越权、重复生效或公开字段泄漏均阻断发布。回退时关闭页面和路由，停写并核对在途事务，再撤服务配置，保留账本与事件供恢复。

## 待确认事项

建议一次批准本版三项取舍。

1. 单仓独立库，管理员手工建账和增减，只读可查，允许草稿备货。未建账不自动补零。
2. Mall 只在详情显示状态，不披露数量，故障保留商品内容。
3. 本期完成本地命令、流水和 Outbox 原子验证。订单编排、真实消息投递和支付补偿随交易阶段联调。
