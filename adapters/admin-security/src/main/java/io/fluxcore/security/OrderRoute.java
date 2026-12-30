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
    FULFILLMENTS("GET"), FULFILLMENT("GET"), SHIP("POST"), RECEIVE("POST"),
    SEARCH("GET"), STAFF_SEARCH("GET"), PROGRESS("GET"),
    PREVIEW("POST"), RESULT("GET"), ORDERS("GET", "POST"), DETAIL("GET"), ADMIN("GET"), CANCEL("POST"), PAY("POST"), PAYMENT_RECORD("GET");

    public final List<String> methods;

    OrderRoute(String... methods) {
        this.methods = List.of(methods);
    }

    public boolean mall() {
        return this != FULFILLMENTS && this != FULFILLMENT && this != SHIP && this != STAFF_SEARCH && this != PROGRESS && this != ADMIN && this != PAYMENT_RECORD;
    }

    public boolean fulfillment() {
        return this == FULFILLMENTS || this == FULFILLMENT || this == SHIP || this == RECEIVE;
    }

    public static OrderRoute match(String path) {
        if (path.equals("/api/admin/fulfillments")) {
            return FULFILLMENTS;
        }
        if (path.matches("/api/admin/fulfillments/FC[A-F0-9]{32}")) {
            return FULFILLMENT;
        }
        if (path.matches("/api/admin/fulfillments/FC[A-F0-9]{32}/ship")) {
            return SHIP;
        }
        if (path.matches("/api/mall/orders/FC[A-F0-9]{32}/receive")) {
            return RECEIVE;
        }
        if (path.equals("/api/mall/search/orders")) {
            return SEARCH;
        }
        if (path.equals("/api/admin/search/orders")) {
            return STAFF_SEARCH;
        }
        if (path.equals("/api/admin/search/orders/progress")) {
            return PROGRESS;
        }
        if (path.equals("/api/mall/order-previews")) {
            return PREVIEW;
        }
        if (path.equals("/api/mall/orders")) {
            return ORDERS;
        }
        if (path.matches("/api/mall/order-previews/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/result")) {
            return RESULT;
        }
        if (path.matches("/api/mall/orders/FC[A-F0-9]{32}")) {
            return DETAIL;
        }
        if (path.matches("/api/admin/orders/FC[A-F0-9]{32}")) {
            return ADMIN;
        }
        if (path.matches("/api/mall/orders/FC[A-F0-9]{32}/cancel")) {
            return CANCEL;
        }
        if (path.matches("/api/mall/orders/FC[A-F0-9]{32}/simulate-payment")) {
            return PAY;
        }
        if (path.matches("/api/admin/payments/by-order/FC[A-F0-9]{32}")) {
            return PAYMENT_RECORD;
        }
        return null;
    }
}
