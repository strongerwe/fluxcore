package io.fluxcore.auth.staff;

/**
 * 为每个认证上下文固定客户端、来源、受众与目录。
 *
 * <p>类型：record；源文件：Realm.java</p>
 * <p>创建时间：2026-12-18 15:28:51</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
record Realm(String site, String origin, String prefix, String subject) {
    static final Realm ADMIN = new Realm("admin", "http://127.0.0.1:5174", "", "staff");
    static final Realm MALL = new Realm("mall", "http://127.0.0.1:5173", "/mall", "customer");

    String issuer() { return "http://[::1]:18081" + prefix; }
    String client() { return "fluxcore-" + site + "-web"; }
    String callback() { return origin + "/auth/callback"; }
    String audience() { return "fluxcore-" + site + "-api"; }
    String scope() { return site + ".access"; }
    String service(String role) { return "fluxcore-" + (this == MALL ? "mall-" : "") + role; }
}
