package io.fluxcore.user.staff;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 为认证中心提供仅限服务身份调用的员工校验接口。
 *
 * <p>类型：class；源文件：InternalStaffController.java</p>
 * <p>创建时间：2026-12-18 12:56:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("staff-local")
@RequestMapping(path = "/internal/staff", consumes = "application/json")
final class InternalStaffController {
    private final StaffAuthentication authentication;

    InternalStaffController(StaffAuthentication authentication) {
        this.authentication = authentication;
    }

    @PostMapping("/authenticate")
    ResponseEntity<?> authenticate(@RequestBody JsonNode input) {
        if (input.size() != 2 || !input.path("login").isTextual() || !input.path("password").isTextual()) {
            return ResponseEntity.badRequest().build();
        }
        var identity = authentication.authenticate(input.get("login").textValue(), input.get("password").textValue());
        return identity == null ? ResponseEntity.status(401).build() : ResponseEntity.ok(identity);
    }

    @PostMapping("/session-check")
    ResponseEntity<?> check(@RequestBody JsonNode input) {
        var version = input.path("sessionVersion");
        if (input.size() != 2 || !input.path("sub").isTextual() || !version.isIntegralNumber()
                || !version.canConvertToLong()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(Map.of("active", authentication.active(input.get("sub").textValue(), version.longValue())));
    }
}
