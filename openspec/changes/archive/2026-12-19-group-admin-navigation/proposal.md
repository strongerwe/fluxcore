## Why

用户要求后台按管理中心、商品中心组织功能，营销业务上线后再增加营销中心。当前登录后的 [StaffView](../../../../fluxcore-admin/src/views/StaffView.vue) 平铺四项业务，工作台只提供三项，缺少类目与品牌。手机将整个菜单称为商品导航，入口还依赖商品权限。此前 [BUG-004](../../../../doc/FluxCore-Bug防复发清单.md) 已暴露只验证直达地址的遗漏。

## What Changes

- 工作台独立保留。管理中心包含人员管理，商品中心包含商品管理、类目与品牌和库存管理。顶部中心与可折叠侧栏、手机抽屉及无侧栏的工作台按相同顺序和权限展示。
- 不新增营销占位、中心中转页或业务权限。保留既有链接、登录回跳、查询参数和未保存修改保护。无破坏性变更或数据迁移。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- web-applications 在[现有导航与恢复能力](../../../specs/web-applications/spec.md)中补充已登录 Admin 的分组及入口一致性要求。

## Impact

仅影响 fluxcore-admin 的员工模式和浏览器回归检查。Mall、Auth、Gateway、数据库、接口及库存服务归属均不变。库存功能沿用当前在途变更 add-inventory-management，不改变其验收状态。
