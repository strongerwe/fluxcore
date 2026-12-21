package io.fluxcore.security;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 定义商城私有资源的路径与方法白名单，供网关和资源端独立核对。
 *
 * <p>类型：enum；源文件：MallRoute.java</p>
 * <p>创建时间：2026-12-20 21:09:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
public enum MallRoute {
    BOOK("addresses", "GET", "POST"),
    ADDRESS("addresses/[1-9][0-9]{0,18}", "PUT", "DELETE"),
    DEFAULT("addresses/[1-9][0-9]{0,18}/default", "PUT"),
    CART("cart", "GET"),
    VERSION("cart/version", "GET"),
    ADD("cart/items", "POST"),
    ITEM("cart/items/[1-9][0-9]{0,18}", "PUT", "DELETE");

    private final Pattern pattern;
    public final List<String> methods;
    public final boolean cart;

    MallRoute(String path, String... methods) {
        pattern = Pattern.compile("/api/mall/" + path);
        this.methods = List.of(methods);
        cart = path.startsWith("cart");
    }

    public static MallRoute match(String path) {
        for (var route : values()) {
            if (route.pattern.matcher(path).matches()) {
                return route;
            }
        }
        return null;
    }
}
