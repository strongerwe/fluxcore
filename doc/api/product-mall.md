# Mall 商品浏览 API v1 · 待评审

[OpenAPI](product-mall.openapi.yaml) · [后台维护接口](product-admin.md) · [页面与交互](../../openspec/changes/archive/2026-12-19-add-product-catalog/frontend-design.md)

经 Gateway 18080 到 Product 18083。只允许下列两个 GET 无凭据访问。商城公开页面主动省略令牌。携带凭据时按 Mall 身份校验，要求 mall.access、customer 主体和有效会话，拒绝过期或跨端令牌。登录前后返回相同的公开数据。

| 操作 | 输入 | data 白名单 |
| --- | --- | --- |
| GET /api/mall/products | keyword 按商品名称字面包含匹配，page 从 1 起，size 默认 20 最大 50 | page、size、total、items。每项仅有 id、name、categoryName、brandName、minPriceCent |
| GET /api/mall/products/{id} | 正整数字符串 ID，无查询参数 | id、name、categoryName、brandName、skus。每个 SKU 仅有 id、specs、priceCent |

只返回类目和品牌启用、已上架且有启用 SKU 的商品，按 SPU ID 倒序。列表总数按 SPU 统计，最低价只取启用 SKU。详情按 SKU ID 升序。金额均为整数分。价格不包含优惠，商品展示不保证库存和下单资格。下例为详情响应的 data 字段。

```json
{
  "id":"101","name":"随行音箱","categoryName":"音频设备","brandName":"声屿",
  "skus":[{"id":"202","specs":{"颜色":"绿色","容量":"标准版"},"priceCent":22900}]
}
```

上例中橙色款已停用。列表起价同步变为 22900。禁止返回内部编码、版本、启停状态、操作人、库存和审计字段。搜索无命中返回 200 空页。详情不可见与不存在统一 404 PRODUCT_NOT_FOUND。无写入，无变更审计。失败只允许手动重查。

响应统一为 code、message、data、traceId，失败 data 为 null，X-Trace-Id 与正文一致，Cache-Control 为 no-store。未知或重复参数、请求体返回 400 INVALID_ARGUMENT。身份错误 401 UNAUTHENTICATED，缺少范围 403 ACCESS_DENIED，依赖不可用 503 DEPENDENCY_UNAVAILABLE，意外错误 500 INTERNAL_ERROR。未登记路径 404，已知路径不支持的方法 405。
