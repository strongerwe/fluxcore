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
    SALE_OPS("GET"),
    SALE_LIST("GET"), SALE_STAFF("GET"), SALE_BUYER("GET"), SALE_APPLY("GET","POST"),
    SALE_REVIEW("POST"), SALE_INSPECT("POST"), SALE_WITHDRAW("POST"), SALE_RETURN("POST"),
    SALE_ADMIN_REQUEST("GET"), SALE_MALL_REQUEST("GET"),
    FULFILLMENTS("GET"), FULFILLMENT("GET"), SHIP("POST"), RECEIVE("POST"),
    SEARCH("GET"), STAFF_SEARCH("GET"), PROGRESS("GET"),
    PREVIEW("POST"), RESULT("GET"), ORDERS("GET", "POST"), DETAIL("GET"), ADMIN("GET"), CANCEL("POST"), PAY("POST"), PAYMENT_RECORD("GET");

    public final List<String> methods;

    OrderRoute(String... methods) {
        this.methods = List.of(methods);
    }

    public boolean mall() {
        if (afterSales()) {
            return switch (this) {
                case SALE_BUYER, SALE_APPLY, SALE_WITHDRAW, SALE_RETURN, SALE_MALL_REQUEST -> true;
                default -> false;
            };
        }
        return this != FULFILLMENTS && this != FULFILLMENT && this != SHIP && this != STAFF_SEARCH && this != PROGRESS && this != ADMIN && this != PAYMENT_RECORD;
    }

    public boolean fulfillment() {
        return this == FULFILLMENTS || this == FULFILLMENT || this == SHIP || this == RECEIVE;
    }

    public boolean afterSales() {
        return name().startsWith("SALE_");
    }

    public static OrderRoute match(String path) {
        if (path.matches("/api/admin/operations/after-sales/(exceptions|checks(/AS[A-F0-9]{32})?|recoveries(/[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12})?)")) {
            return SALE_OPS;
        }
        if (path.contains("/after-sales")) {
            if (path.matches("/api/mall/orders/FC[A-F0-9]{32}/after-sales")) {
                return SALE_APPLY;
            }
            if (path.equals("/api/admin/after-sales")) {
                return SALE_LIST;
            }
            if (path.matches("/api/(mall|admin)/after-sales/requests/[a-f0-9-]{36}")) {
                return path.startsWith("/api/mall/") ? SALE_MALL_REQUEST : SALE_ADMIN_REQUEST;
            }
            if (path.matches("/api/admin/after-sales/AS[A-F0-9]{32}(/review|/inspection)?")) {
                return path.endsWith("/review") ? SALE_REVIEW : path.endsWith("/inspection") ? SALE_INSPECT : SALE_STAFF;
            }
            if (path.matches("/api/mall/after-sales/AS[A-F0-9]{32}(/withdraw|/return-shipment)?")) {
                return path.endsWith("/withdraw") ? SALE_WITHDRAW : path.endsWith("/return-shipment") ? SALE_RETURN : SALE_BUYER;
            }
            return null;
        }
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
