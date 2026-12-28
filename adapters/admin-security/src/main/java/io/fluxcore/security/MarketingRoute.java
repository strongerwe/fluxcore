package io.fluxcore.security;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 限定两端营销请求的路径、方法与匿名读取范围。
 *
 * <p>类型：enum；源文件：MarketingRoute.java</p>
 * <p>创建时间：2026-12-21 11:57:49</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
public enum MarketingRoute {
    MESSAGES(false,"grant-messages","GET"),
    MESSAGE(false,"grant-messages/:id","GET"),
    REQUEUE(false,"grant-messages/:id/requeue","POST"),
    DECISION(false,"grant-receipts/:id","GET"),
    LIST(false, "campaigns","GET","POST"),
    SINGLE(false,"campaigns/:id","GET","PUT"),
    PUBLISH(false,"campaigns/:id/publish","POST"),
    STOP(false,"campaigns/:id/stop","POST"),
    PROGRESS(false,"campaigns/:id/progress","GET"),
    RECEIPT(false,"operations/:id","GET"),
    PUBLIC_LIST(true,"campaigns","GET"),
    PUBLIC_SINGLE(true,"campaigns/:id","GET"),
    CLAIM(true,"campaigns/:id/claim","GET","POST"),
    FEEDBACK(true,"campaigns/:id/claim-feedback","GET"),
    HISTORY(true,"claims","GET"),
    WALLET(true,"benefits","GET"),
    BENEFIT(true,"benefits/:id","GET");

    public final boolean mall;
    public final List<String> methods;
    private final Pattern path;

    MarketingRoute(boolean mall, String suffix, String... methods) {
        this.mall = mall;
        this.methods = List.of(methods);
        path = Pattern.compile("/api/" + (mall ? "mall" : "admin") + "/marketing/" +
                suffix.replace(":id", "[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"));
    }

    public boolean intervention() {
        return this == MESSAGES || this == MESSAGE || this == REQUEUE || this == DECISION;
    }

    public boolean enabled(org.springframework.core.env.Environment env) {
        return !intervention() || env.getProperty("fluxcore.marketing.messages.enabled", Boolean.class, false);
    }

    public String permission(String method) {
        if (intervention()) {
            return this == REQUEUE ? "marketing-message:requeue" : "marketing-message:read";
        }
        return "GET".equals(method) && this != RECEIPT ? "marketing:read" : "marketing:write";
    }

    public boolean anonymous() {
        return this == PUBLIC_LIST || this == PUBLIC_SINGLE;
    }

    public static MarketingRoute match(String path) {
        for (var route : values()) {
            if (route.path.matcher(path).matches()) {
                return route;
            }
        }
        return null;
    }
}
