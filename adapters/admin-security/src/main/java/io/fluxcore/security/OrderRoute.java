package io.fluxcore.security;

import java.util.List;

/**
 * 限定订单接口的路径、身份域和允许方法。
 *
 * <p>类型：enum；源文件：OrderRoute.java</p>
 * <p>创建时间：2026-12-20 21:33:58</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
public enum OrderRoute {
    PREVIEW("POST"), RESULT("GET"), ORDERS("GET", "POST"), DETAIL("GET"), ADMIN("GET");

    public final List<String> methods;

    OrderRoute(String... methods) {
        this.methods = List.of(methods);
    }

    public boolean mall() {
        return this != ADMIN;
    }

    public static OrderRoute match(String path) {
        if (path.equals("/api/mall/order-previews")) return PREVIEW;
        if (path.equals("/api/mall/orders")) return ORDERS;
        if (path.matches("/api/mall/order-previews/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/result")) return RESULT;
        if (path.matches("/api/mall/orders/FC[A-F0-9]{32}")) return DETAIL;
        if (path.matches("/api/admin/orders/FC[A-F0-9]{32}")) return ADMIN;
        return null;
    }
}
