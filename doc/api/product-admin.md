# Admin 商品管理 API v1 · 待评审

[OpenAPI](product-admin.openapi.yaml) · [领域设计](../../openspec/changes/archive/2026-12-19-add-product-catalog/design.md) · [商城公开接口](product-mall.md) · [页面与交互](../../openspec/changes/archive/2026-12-19-add-product-catalog/frontend-design.md)

经 Gateway 18080 转发至 Product 18083。使用现有 Admin Bearer、admin.access 和 staff 主体。全部数据范围为本平台目录。ADMIN 获得读、写、发布三项权限，READ_ONLY 仅有读。每个服务端入口重新验证。以下路径均加 `/api/admin`；categories 和 brands 分别登记。

| 操作 | 方法与路径 | 权限 | 成功结果 |
| --- | --- | --- | --- |
| 类目或品牌列表 | GET /categories、/brands | product:read | 200，分页，含停用项 |
| 新建 | POST /categories、/brands | product:write | 201，code、name 创建启用项 |
| 编辑与启停 | PUT /categories/{id}、/brands/{id} | product:write | 200，提交 name、enabled、version |
| 商品列表、详情 | GET /products、/products/{id} | product:read | 200，列表含全部状态，详情含停用 SKU |
| 新建商品 | POST /products | product:write | 201，返回草稿及 SKU ID |
| 整款编辑 | PUT /products/{id} | product:write | 200，提交版本和完整规格列表，禁止同时改发布状态 |
| 上下架 | PUT /products/{id}/status | product:publish | 200，只接受 version 和目标 ONLINE 或 OFFLINE |

创建商品示例，ID 均作为字符串传输。

```json
{
  "code": "S1",
  "name": "随行音箱",
  "categoryId": "10",
  "brandId": "20",
  "skus": [
    {"code":"S1-ORANGE","specs":{"颜色":"橙色","容量":"标准版"},"priceCent":19900,"enabled":true},
    {"code":"S1-GREEN","specs":{"颜色":"绿色","容量":"标准版"},"priceCent":22900,"enabled":true}
  ]
}
```

编辑时去掉 SPU 的 code，加入 version。既有 SKU 必须提交原 id、code、specs，新增 SKU 不带 id。拒绝其他商品的 SKU、遗漏旧行和未知字段。启用中的 SKU 至少保留一个才能维持上架。列表支持 code 精确查证、keyword 名称字面包含、page 从 1 起、size 默认 20 最大 50，按 id 倒序。所有过滤条件取交集，未知参数或重复参数返回 400。

返回 ApiResponse 的 code、message、data、traceId。响应 X-Trace-Id 与正文一致，Cache-Control 为 no-store。失败 data 为 null。400 INVALID_ARGUMENT，401 UNAUTHENTICATED，403 ACCESS_DENIED，404 PRODUCT_NOT_FOUND（含类目和品牌），409 CATALOG_CONFLICT（唯一键、版本、引用或状态），503 DEPENDENCY_UNAVAILABLE，500 INTERNAL_ERROR。创建和修改不自动重试，未知结果按 code 或 ID 重查。成功变更与审计同事务，读操作记录追踪号和结果。见[事务约束](../../openspec/changes/archive/2026-12-19-add-product-catalog/database-design.md)。
