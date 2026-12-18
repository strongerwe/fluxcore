# 商品中心联合设计确认记录

## v1 · 2026-12-18

- 变更 `add-product-catalog`，来源为[路线图](../../../ROADMAP.md)第 2 周与用户要求的前后端联合评审。
- 用户在查看商品中心 v1 联合设计、原型和契约后回复「确认设计」。这是首次确认，覆盖 AC-001 至 AC-013。评审原稿保留当时的状态字样，批准状态以本记录为准。
- 同意 Admin 维护一级类目、品牌、商品、规格和发布，Mall 匿名查询与选规格，User 扩展权限，Gateway 与 Product 分端鉴权，Product 以同端本人接口复核并独占本机 fluxcore_product。范围包括 11 个后台操作和 2 个商城查询。库存、购物车、下单、营销、上传和 ES 延后。
- 最后一次权限复核与本地提交之间仍存在跨库竞态。持锁等待时间、旧客户端枚举兼容、真实授权、数据库并发与执行计划、双端真实联调及回退均待验证。原型只提供演示。确认时尚无迁移 SQL，后续依据库表设计编写及验证。

| 已确认材料 | 原路径 | 快照目录 |
| --- | --- | --- |
| 提案与场景 | [提案](proposal.md)、[商品](specs/product-catalog/spec.md)、[授权](specs/admin-access/spec.md) | [变更目录](baseline/v1/openspec/changes/add-product-catalog/) |
| 服务与数据库 | [联合方案](design.md)、[数据库](database-design.md) | [变更目录](baseline/v1/openspec/changes/add-product-catalog/) |
| 双端页面与示意 | [页面方案](frontend-design.md)、[原型](prototype.html)、art/、preview/ | [原型及相邻资源](baseline/v1/openspec/changes/add-product-catalog/prototype.html) |
| 两端接口 | [Admin](../../../doc/api/product-admin.md)、[Mall](../../../doc/api/product-mall.md) 及对应 .openapi.yaml | [接口目录](baseline/v1/doc/api/) |

[SHA-256 清单](baseline/v1/SHA256SUMS)按仓库相对路径记录。仓库根目录执行 `shasum -a 256 -c openspec/changes/add-product-catalog/baseline/v1/SHA256SUMS` 核对工作文件。在 baseline/v1 内执行 `shasum -a 256 -c SHA256SUMS` 核对快照。后续范围变化保留 v1，列出差异与受影响场景后再确认。
