package io.fluxcore.user.customer;

import io.fluxcore.common.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 只返回当前消费者的公开字段，拒绝外部指定资源归属。
 *
 * <p>类型：class；源文件：MallMeController.java</p>
 * <p>创建时间：2026-12-18 15:32:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("staff-local & mall-local")
final class MallMeController {
    @GetMapping("/api/mall/me")
    ResponseEntity<?> me(@AuthenticationPrincipal MallAuthentication.ProfileData customer,
                         @RequestAttribute(TraceId.KEY) String trace, HttpServletRequest request) {
        if (request.getQueryString() != null || request.getContentLengthLong() > 0
                || request.getHeader("Transfer-Encoding") != null) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                    .body(ApiResponse.failure(ApiError.INVALID_ARGUMENT, trace));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(customer, trace));
    }
}
