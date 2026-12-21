package io.fluxcore.security;

import java.util.regex.Pattern;

/**
 * 限定库存对外开放的路径、方法和库存权限点。
 *
 * <p>类型：enum；源文件：InventoryRoute.java</p>
 * <p>创建时间：2026-12-19 10:30:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
public enum InventoryRoute {
    BALANCE("/api/admin/inventory/skus/{id}", "GET"),
    INIT("/api/admin/inventory/skus/{id}/initializations", "POST"),
    ADJUST("/api/admin/inventory/skus/{id}/adjustments", "POST"),
    MOVEMENTS("/api/admin/inventory/skus/{id}/movements", "GET"),
    RECEIPT("/api/admin/inventory/receipts/[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}", "GET"),
    AVAILABILITY("/api/mall/products/{id}/skus/{id}/availability", "GET");

    private final Pattern pattern;
    public final String method;

    InventoryRoute(String path, String method) {
        pattern = Pattern.compile(path.replace("{id}", "[1-9][0-9]{0,18}"));
        this.method = method;
    }

    public boolean mall() { return this == AVAILABILITY; }
    public String permission() { return method.equals("GET") ? "inventory:read" : "inventory:write"; }

    public static InventoryRoute match(String path) {
        for (var route : values()) {
            if (route.pattern.matcher(path).matches()) {
                return route;
            }
        }
        return null;
    }
}
