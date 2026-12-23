package io.fluxcore.security;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 在网关与商品服务独立匹配商品契约的原始路径、方法和权限。
 *
 * <p>类型：enum；源文件：CatalogRoute.java</p>
 * <p>创建时间：2026-12-18 17:21:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public enum CatalogRoute {
    CATEGORIES("/api/admin/categories", "GET", "POST"),
    CATEGORY("/api/admin/categories/{id}", "PUT"),
    BRANDS("/api/admin/brands", "GET", "POST"),
    BRAND("/api/admin/brands/{id}", "PUT"),
    PRODUCTS("/api/admin/products", "GET", "POST"),
    PRODUCT("/api/admin/products/{id}", "GET", "PUT"),
    STATUS("/api/admin/products/{id}/status", "PUT"),
    SEARCH("/api/mall/search/products", "GET"),
    MALL_LIST("/api/mall/products", "GET"),
    MALL_DETAIL("/api/mall/products/{id}", "GET");

    private final Pattern pattern;
    public final List<String> methods;

    CatalogRoute(String path, String... methods) {
        this.pattern = Pattern.compile(path.replace("{id}", "[1-9][0-9]{0,18}"));
        this.methods = List.of(methods);
    }

    public static CatalogRoute match(String path) {
        for (var route : values()) {
            if (route.pattern.matcher(path).matches()) {
                return route;
            }
        }
        return null;
    }

    public boolean mall() {
        return this == SEARCH || this == MALL_LIST || this == MALL_DETAIL;
    }

    public String permission(String method) {
        if (!methods.contains(method) || mall()) {
            throw new IllegalArgumentException();
        }
        if (this == STATUS) {
            return "product:publish";
        }
        return method.equals("GET") ? "product:read" : "product:write";
    }
}
