# 商品目录 v1 · 待评审

## Why

[第 2 周路线图](../../../../ROADMAP.md)要求运营上架后消费者可以浏览商品。当前 Product 只有健康入口，商城分类由页面静态数据生成。首期要验证运营维护的同一组 SKU 能否以正确的展示价格出现在商城，下架后能否及时隐藏。

## What Changes

- 商品中心维护一级类目、品牌、商品款式 SPU 和可选规格 SKU。以人民币分保存各 SKU 标价。
- Admin 提供维护、改价和上架入口。Mall 提供匿名列表、按名称筛选、详情和规格选择，只展示可见数据。
- User 在现有员工权限集合增加商品权限。Gateway 增加明确的商品路由，Product 独立复核身份和权限。
- 本期不承诺有货，不做库存初始化、购物车、订单、营销定价、图片上传或 ES 投影。保留现有独立预览。

## Capabilities

### New Capabilities

- product-catalog：商品维护、发布规则、双端访问和公开展示。

### Modified Capabilities

- admin-access：在显式商品联调模式下扩充员工本人接口的权限集合。

## Impact

涉及 Product、Gateway、User、Admin、Mall 和拟新增的独立 MySQL 库。复用现有 Auth 客户端与签名规则。原有人员接口与商城本人接口路径和主体保持不变。**BREAKING** [现有 Admin OpenAPI](../../../../doc/api/admin.openapi.yaml) 的 permissions 为封闭枚举。实施时先扩展枚举并回归严格客户端，再启用新权限。未开启商品联调时继续返回现有值。无生产环境变更。[双端页面方案](frontend-design.md)和[交互原型](prototype.html)与服务、数据库和接口在[联合评审入口](design.md)一次确认。
