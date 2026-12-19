package io.fluxcore.user.api.admin;

import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/**
 * 从经内省和主库校验的请求身份返回本人信息。
 *
 * <p>类型：class；源文件：AdminMeController.java</p>
 * <p>创建时间：2026-12-18 13:20:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Profile("staff-local")
@RestController
final class AdminMeController {
    private final boolean products;
    private final boolean inventory;

    AdminMeController(org.springframework.core.env.Environment environment) {
        inventory = environment.matchesProfiles("inventory-local");
        products = environment.matchesProfiles("product-local");
    }

    @GetMapping("/api/admin/me")
    ResponseEntity<ApiResponse<AdminIdentity>> me(@AuthenticationPrincipal AdminIdentity identity,
                                                 @RequestAttribute(TraceId.KEY) String traceId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(products ? identity.withProducts(inventory) : identity, traceId));
    }
}
