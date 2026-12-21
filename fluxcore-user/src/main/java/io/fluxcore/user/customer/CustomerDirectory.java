package io.fluxcore.user.customer;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.user.staff.StaffPasswords;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 仅对商城服务身份开放注册、验密和会话复核。
 *
 * <p>类型：class；源文件：CustomerDirectory.java</p>
 * <p>创建时间：2026-12-18 15:31:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("staff-local & mall-local")
@RequestMapping(path = "/internal/customer", consumes = "application/json")
final class CustomerDirectory {
    private final CustomerMapper accounts;
    private final String dummy = StaffPasswords.hash(UUID.randomUUID().toString());

    CustomerDirectory(CustomerMapper accounts) { this.accounts = accounts; }

    private String login(JsonNode input) {
        String value = input.path("login").textValue();
        if (value == null || !value.strip().matches("[A-Za-z0-9_-]{3,64}")) {
            return null;
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    @PostMapping("/register")
    ResponseEntity<?> register(@RequestBody JsonNode input) {
        String login = login(input);
        String name = input.path("displayName").textValue();
        if (input.size() != 3 || login == null || name == null || name.isBlank()
                || name.strip().codePoints().count() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
            return ResponseEntity.badRequest().build();
        }
        String hash;
        try {
            hash = StaffPasswords.hash(input.path("password").textValue());
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().build();
        }
        try {
            if (accounts.register(login, name.strip(), hash) != 1) {
                throw new IllegalStateException("注册结果未知");
            }
            return ResponseEntity.ok(Map.of("created", true));
        } catch (DuplicateKeyException conflict) {
            if (!conflict.getMostSpecificCause().getMessage().contains("uk_customer_login")) {
                throw conflict;
            }
            return ResponseEntity.status(409).build();
        }
    }

    @PostMapping("/authenticate")
    ResponseEntity<?> authenticate(@RequestBody JsonNode input) {
        if (input.size() != 2 || !input.path("password").isTextual()) {
            return ResponseEntity.badRequest().build();
        }
        String login = login(input);
        var row = login == null ? null : accounts.credentials(login);
        boolean matches = StaffPasswords.matches(input.get("password").textValue(),
                row == null ? dummy : (String) row.get("hash"));
        if (matches && row != null) {
            long id = ((Number) row.get("id")).longValue();
            long version = ((Number) row.get("version")).longValue();
            if (accounts.current(id, version) != null) {
                return ResponseEntity.ok(Map.of("sub", "customer:" + id, "sessionVersion", version));
            }
        }
        return ResponseEntity.status(401).build();
    }

    @PostMapping("/session-check")
    ResponseEntity<?> check(@RequestBody JsonNode input) {
        String sub = input.path("sub").asText("");
        var version = input.path("sessionVersion");
        if (input.size() != 2 || !sub.matches("customer:[1-9][0-9]{0,18}")
                || !version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) {
            return ResponseEntity.badRequest().build();
        }
        try {
            boolean active = accounts.current(Long.parseLong(sub.substring(9)), version.longValue()) != null;
            return ResponseEntity.ok(Map.of("active", active));
        } catch (NumberFormatException overflow) {
            return ResponseEntity.badRequest().build();
        }
    }
}
