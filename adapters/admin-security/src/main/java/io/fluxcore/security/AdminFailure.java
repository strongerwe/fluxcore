package io.fluxcore.security;

import io.fluxcore.common.ApiError;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

/**
 * 统一后台认证失败状态及脱敏的业务错误响应。
 *
 * <p>类型：record；源文件：AdminFailure.java</p>
 * <p>创建时间：2026-12-18 13:20:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public record AdminFailure(int status, ApiError error, String challenge) {
    public static AdminFailure from(Exception failure, boolean supplied) {
        return from(failure, supplied, AdminTokens.Domain.STAFF);
    }

    public static AdminFailure from(Exception failure, boolean supplied, AdminTokens.Domain domain) {
        String code = failure instanceof OAuth2AuthenticationException oauth ? oauth.getError().getErrorCode() : "";
        return switch (code) {
            case "temporarily_unavailable" -> new AdminFailure(503, ApiError.DEPENDENCY_UNAVAILABLE, null);
            case "insufficient_scope" -> new AdminFailure(403, ApiError.ACCESS_DENIED,
                    "Bearer error=\"insufficient_scope\", scope=\"" + domain.scope + "\"");
            case "access_denied" -> new AdminFailure(403, ApiError.ACCESS_DENIED, null);
            default -> new AdminFailure(401, ApiError.UNAUTHENTICATED,
                    supplied ? "Bearer error=\"invalid_token\"" : "Bearer");
        };
    }
}
