package io.fluxcore.user.api.admin;

import java.util.List;

/**
 * 仅向后台返回当前员工身份及按角色推导的权限点。
 *
 * <p>类型：record；源文件：AdminIdentity.java</p>
 * <p>创建时间：2026-12-18 13:20:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public record AdminIdentity(String id, String login, String displayName, String role, List<String> permissions) {
    AdminIdentity withProducts() {
        return withProducts(false);
    }

    AdminIdentity withProducts(boolean inventory) {
        var expanded = new java.util.ArrayList<>(permissions);
        expanded.add("product:read");
        if (inventory) {
            expanded.add("inventory:read");
        }
        if ("ADMIN".equals(role)) {
            expanded.add("product:write");
            expanded.add("product:publish");
            if (inventory) {
                expanded.add("inventory:write");
            }
        }
        return new AdminIdentity(id, login, displayName, role, List.copyOf(expanded));
    }

    static List<String> permissionsFor(String role) {
        return switch (role) {
            case "ADMIN" -> List.of("self:read", "staff:read", "staff:create", "staff:edit", "staff:role", "staff:status");
            case "READ_ONLY" -> List.of("self:read", "staff:read");
            default -> throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException("access_denied");
        };
    }
}
