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
    private final java.util.Set<String> saleReaders, reviewers, inspectors;
    private final java.util.Set<String> fulfillmentReaders;
    private final java.util.Set<String> shippers;
    private final java.util.List<String> orderReaders;

    private static java.util.Set<String> fulfillment(org.springframework.core.env.Environment env, String key) {
        if (!env.matchesProfiles("order-local & payment-local & fulfillment-local")) {
            return java.util.Set.of();
        }
        return java.util.Arrays.stream(env.getProperty(key.startsWith("after-sales.") ? "fluxcore."+key : "fluxcore.fulfillment."+key, "").split(","))
                .map(String::trim).filter(id -> id.matches("[1-9][0-9]*")).collect(java.util.stream.Collectors.toSet());
    }
    private final java.util.Set<String> opsReaders;
    private final java.util.Set<String> paymentReaders;
    private final boolean products;
    private final boolean inventory;

    private final java.util.Set<String> marketingReaders, marketingWriters;
    private final java.util.Set<String> messageReaders, messageOperators;

    private static java.util.Set<String> allowed(org.springframework.core.env.Environment env, String key) {
        if (!env.matchesProfiles("marketing-local")) {
            return java.util.Set.of();
        }
        return java.util.Arrays.stream(env.getProperty("fluxcore.marketing." + key, "").split(","))
                .map(String::trim).filter(i -> i.matches("[1-9][0-9]*")).collect(java.util.stream.Collectors.toSet());
    }

    AdminMeController(org.springframework.core.env.Environment environment) {
        opsReaders = environment.matchesProfiles("after-sales-local & after-sales-ops-local")
                ? fulfillment(environment,"after-sales.ops.readers") : java.util.Set.of();
        saleReaders = environment.matchesProfiles("after-sales-local") ? fulfillment(environment,"after-sales.readers") : java.util.Set.of();
        reviewers = fulfillment(environment,"after-sales.reviewers");
        inspectors = fulfillment(environment,"after-sales.inspectors");
        fulfillmentReaders = fulfillment(environment, "readers");
        shippers = fulfillment(environment, "shippers");
        messageReaders = environment.getProperty("fluxcore.marketing.messages.enabled", Boolean.class, false)
                ? allowed(environment, "messages.readers") : java.util.Set.of();
        messageOperators = environment.getProperty("fluxcore.marketing.messages.requeue", Boolean.class, false)
                ? allowed(environment, "messages.operators") : java.util.Set.of();
        marketingReaders = allowed(environment, "readers");
        marketingWriters = allowed(environment, "writers");
        orderReaders = environment.matchesProfiles("order-local")
                ? java.util.Arrays.stream(environment.getProperty("fluxcore.order.readers", "").split(","))
                    .map(String::trim).filter(id -> id.matches("[1-9][0-9]*")).toList()
                : java.util.List.of();
        paymentReaders = environment.matchesProfiles("payment-local")
                ? java.util.Arrays.stream(environment.getProperty("fluxcore.payment.readers", "").split(","))
                    .map(String::trim).filter(id -> id.matches("[1-9][0-9]*")).collect(java.util.stream.Collectors.toSet())
                : java.util.Set.of();
        inventory = environment.matchesProfiles("inventory-local");
        products = environment.matchesProfiles("product-local");
    }

    @GetMapping("/api/admin/me")
    ResponseEntity<ApiResponse<AdminIdentity>> me(@AuthenticationPrincipal AdminIdentity identity,
                                                 @RequestAttribute(TraceId.KEY) String traceId) {
        if (messageReaders.contains(identity.id())) {
            var access = new java.util.ArrayList<>(identity.permissions());
            access.add("marketing-message:read");
            if ("ADMIN".equals(identity.role()) && messageOperators.contains(identity.id())) {
                access.add("marketing-message:requeue");
            }
            identity = new AdminIdentity(identity.id(),identity.login(),identity.displayName(),identity.role(),java.util.List.copyOf(access));
        }
        if (marketingReaders.contains(identity.id())) {
            var access = new java.util.ArrayList<>(identity.permissions());
            access.add("marketing:read");
            if (products && "ADMIN".equals(identity.role()) && marketingWriters.contains(identity.id())) {
                access.add("marketing:write");
            }
            identity = new AdminIdentity(identity.id(),identity.login(),identity.displayName(),identity.role(),java.util.List.copyOf(access));
        }
        if (opsReaders.contains(identity.id())) {
            var permissions = new java.util.ArrayList<>(identity.permissions());
            permissions.add("after-sales-ops:read");
            identity = new AdminIdentity(identity.id(),identity.login(),identity.displayName(),identity.role(),java.util.List.copyOf(permissions));
        }
        if (saleReaders.contains(identity.id())) {
            var permissions = new java.util.ArrayList<>(identity.permissions());
            permissions.add("after-sales:read");
            if ("ADMIN".equals(identity.role()) && reviewers.contains(identity.id())) {
                permissions.add("after-sales:review");
            }
            if ("ADMIN".equals(identity.role()) && inspectors.contains(identity.id())) {
                permissions.add("after-sales:inspect");
            }
            identity = new AdminIdentity(identity.id(),identity.login(),identity.displayName(),identity.role(),java.util.List.copyOf(permissions));
        }
        if (fulfillmentReaders.contains(identity.id())) {
            var permissions = new java.util.ArrayList<>(identity.permissions());
            permissions.add("fulfillment:read");
            if ("ADMIN".equals(identity.role()) && shippers.contains(identity.id())) {
                permissions.add("fulfillment:ship");
            }
            identity = new AdminIdentity(identity.id(), identity.login(), identity.displayName(), identity.role(),
                    java.util.List.copyOf(permissions));
        }
        if (orderReaders.contains(identity.id())) {
            var permissions = new java.util.ArrayList<>(identity.permissions());
            permissions.add("order:read");
            if (paymentReaders.contains(identity.id())) {
                permissions.add("payment:read");
            }
            identity = new AdminIdentity(identity.id(),identity.login(),identity.displayName(),identity.role(),java.util.List.copyOf(permissions));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(products ? identity.withProducts(inventory) : identity, traceId));
    }
}
