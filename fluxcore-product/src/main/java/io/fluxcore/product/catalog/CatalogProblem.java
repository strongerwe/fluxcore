package io.fluxcore.product.catalog;

/**
 * 表示可安全返回给调用方的商品业务失败。
 *
 * <p>类型：class；源文件：CatalogProblem.java</p>
 * <p>创建时间：2026-12-18 17:21:58</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class CatalogProblem extends RuntimeException {
    final int status;
    final String code;

    private CatalogProblem(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static CatalogProblem invalid() {
        return new CatalogProblem(400, "INVALID_ARGUMENT", "请求参数错误");
    }

    static CatalogProblem missing() {
        return new CatalogProblem(404, "PRODUCT_NOT_FOUND", "商品或关联资料不存在");
    }

    static CatalogProblem conflict() {
        return new CatalogProblem(409, "CATALOG_CONFLICT", "编码、版本、引用或状态冲突");
    }

    static void require(boolean valid) {
        if (!valid) {
            throw invalid();
        }
    }
}
