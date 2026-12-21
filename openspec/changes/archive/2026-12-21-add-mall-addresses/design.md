# Day 3 联合评审 · 收货地址 v1

**统一评审入口**　先评审本页和[购物车 v1](../2026-12-21-introduce-cart/design.md)，一次确认两份设计。实施顺序为 User 地址簿、独立 Cart，分别验证和回退。当前均为草案。

[提案](proposal.md) · [规格](specs/mall-addresses/spec.md) · [页面示意](frontend-design.md) · [数据库](database-design.md) · [Mall OpenAPI](mall.openapi.yaml)

## 需求与现状

已有消费者身份及个人中心弹窗，User 维护 customer_account。地址属于消费者，放在 User，Auth 不保存地址。沿用项目 JDK 25、Maven BOM、MyBatis-Plus、MySQL 8.4 与 Vue 3/TypeScript 现有锁文件，无新依赖。基于仓库静态检查，尚未运行本版实现。

## 验收场景

| AC | 场景 | 通过依据 |
| --- | --- | --- |
| 001 | 两买家、员工、伪造身份、跨账号改删 | Gateway 及直连 User 均拒绝，核对数据库无变化 |
| 002 | 首条、改默认、删除直到空 | 隔离库断言非空只有一个默认，手机和桌面刷新一致 |
| 003 | 两页同版本提交、丢响应、事务故障 | 一次成功，重放不重复，异常无半更新 |
| 004 | 手机号粘贴、非法输入、容量 | 前后端参数化用例一致，关联 BUG-001、003 |
| 005 | 登录入口、返回、取消、切号 | 浏览器逐步走通，关联 BUG-002、004 |

## 方案与取舍

集合版本随每次成功写入递增，初始为字符串 0。先读再写，旧版本 409 VERSION_CONFLICT，不自动覆盖，即使两台设备修改不同行也需重新确认。首条强制默认，删除默认时以最早剩余 ID 接替，删除前明确提示。上限 20，列表一次取全，减少默认项分页歧义。手机号仅支持中国大陆，省市区为自由文本，首版不引入行政区字典。地址仅作收货资料，未来订单在服务端按主体读取并另存快照。

## 接口、事件与故障处理

- Mall 经 Gateway 18080 精确匹配 /api/mall/addresses 和契约列出的子资源，进入 User 18082。GET 返回本人完整地址簿；新增 POST，编辑和设默认 PUT，移除 DELETE。成功写仅返回新版本，再查本人列表。ID 和版本均用十进制字符串。
- 两份契约共同遵循[本人查询规则](../../../../doc/api/mall.md)。网关和资源服务分别校验签名、时效、Mall issuer、唯一受众 fluxcore-mall-api、客户端 fluxcore-mall-web、mall.access 与 customer 主体。身份只取认证上下文，拒绝未知字段、重复参数、非法路径和超范围数值，剥离伪造身份头。User 内省后核对账号启用及会话版本，写锁后再核当前账号状态，回滚失败写入。
- 收件字段去首尾空白，拒绝空值和控制字符。手机号前端先去空格及短横线，线上契约为规范 11 位，服务端同样先归一再验证。明文仅在本人操作所需响应和授权库内使用，不持久化至浏览器。仅本机合成资料，生产前另审敏感字段保护和留存周期。
- 通用响应 code、message、data、traceId，错误 data=null，X-Trace-Id 与正文一致，Cache-Control 为 no-store。400 参数错误、401 身份无效、403 缺 scope、404 非本人或缺失、409 版本或容量冲突、503 依赖不可用。网络结果未知只允许重查。仅记录操作、状态、耗时和追踪号，禁止输出请求体、地址和令牌。本人直接维护本地资料，无跨域状态传播，不新增事件。

## 联合评审范围

Mall 首页 → 个人中心 → 地址簿 → 编辑抽屉。Admin 无入口，Auth 沿用托管登录。两份提案共同扩展 [targetPath](../../../../fluxcore-mall/src/auth/protocol.ts) 和 session 恢复分支，仅精确放行已启用的 /account/addresses、/cart，保留原商品和首页规则，拒绝外站和附加参数。未登录需用户触发登录，取消不循环。开关独立，不要求先建购物车。

## 数据库影响

[数据库设计](database-design.md)新增地址簿头和收货地址两表，User 同库事务；无迁移执行、无存量修改。

## 发布、验证与回滚

核对独立测试库 → 迁移 → 现有身份模式下 User、Gateway 追加 address-local → Mall 开启 VITE_ADDRESS_LOCAL。默认关闭时无入口且路径未注册。实施后执行 mvn -pl fluxcore-user,fluxcore-gateway -am verify，隔离 MySQL 及真实双账号联调。两份提案均要求 Mall 按锁安装后执行 pnpm lint、format:check、typecheck、test:unit、build，分别覆盖组合开关、桌面和窄屏。越权、重复写、入口遗漏或丢草稿阻断验收。回退先关闭 Mall 开关，再撤网关和服务配置，保留两表。

## 待确认事项

本版建议 User 同库、每人 20 条、大陆手机号、首条自动默认、删除默认自动接替、集合版本并发控制。与[购物车决策](../2026-12-21-introduce-cart/design.md#待确认事项)同批确认。暂不涉及下单、投递及支付。
