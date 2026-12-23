package io.fluxcore.gateway.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Mono;

import java.util.Set;
import java.util.List;
import org.springframework.http.HttpMethod;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证网关只向下游转发白名单请求头及准确的认证错误。
 *
 * <p>类型：class；源文件：AdminGatewayTest.java</p>
 * <p>创建时间：2026-12-18 13:22:17</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class AdminGatewayTest {
    private final AdminTokens tokens = mock(AdminTokens.class);
    private final ObjectMapper json = new ObjectMapper();

    private MockServerWebExchange exchange() {
        return exchange("/api/admin/me");
    }

    private MockServerWebExchange exchange(String path) {
        var request = MockServerHttpRequest.get(path)
                .header("Authorization", "Bearer example")
                .header("Cookie", "unexpected")
                .header("X-Staff-Id", "100")
                .header("X-Role", "ADMIN")
                .header("X-Forwarded-For", "192.0.2.1").build();
        var exchange = MockServerWebExchange.from(request);
        exchange.getAttributes().put(TraceId.KEY, "m4");
        return exchange;
    }

    @Test
    void mallRejectsStaffScopeAndOwnershipOverrides() {
        var mall = new AdminGateway().mallAccess(tokens, json);
        var staff = Jwt.withTokenValue("example").header("alg", "RS256").claim("scope", "admin.access").build();
        var buyer = Jwt.withTokenValue("example").header("alg", "RS256").claim("scope", "mall.access").build();
        when(tokens.verify("example", "m4")).thenReturn(staff, buyer);
        var wrong = exchange("/api/mall/me");
        mall.filter(wrong, ignored -> fail("员工权限不可访问商城")).block();
        assertEquals(403, wrong.getResponse().getStatusCode().value());
        assertTrue(wrong.getResponse().getHeaders().getFirst("WWW-Authenticate").contains("mall.access"));
        var override = exchange("/api/mall/me?ownerId=1");
        mall.filter(override, ignored -> fail("不允许指定归属")).block();
        assertEquals(400, override.getResponse().getStatusCode().value());
        mall.filter(exchange("/api/mall/me"), downstream -> {
            assertEquals(Set.of("Authorization", "Accept", TraceId.HEADER), downstream.getRequest().getHeaders().keySet());
            return Mono.empty();
        }).block();
    }

    @Test
    void routesOnlyRegisteredStaffMethods() {
        String root = "/api/admin/staff";
        assertEquals(List.of(HttpMethod.GET, HttpMethod.POST),
                AdminGateway.allowed(root));
        for (String field : new String[]{"role", "profile", "status"}) {
            assertEquals(List.of(HttpMethod.PUT), AdminGateway.allowed(root + "/1/" + field));
        }
        for (String suffix : new String[]{"/1", "/1/password", "/1/role/", "/../role", "/1%2F2/role"}) {
            assertTrue(AdminGateway.allowed(root + suffix).isEmpty());
        }
        assertTrue(AdminGateway.allowed("/api/mall/staff").isEmpty());
    }

    @Test
    void forwardsOnlyRequiredHeaders() {
        var jwt = Jwt.withTokenValue("example").header("alg", "RS256").claim("scope", "admin.access").build();
        when(tokens.verify("example", "m4")).thenReturn(jwt);
        new AdminGateway().adminAccess(tokens, json).filter(exchange(), downstream -> {
            var headers = downstream.getRequest().getHeaders();
            assertEquals(Set.of("Authorization", "Accept", TraceId.HEADER), headers.keySet());
            assertEquals("m4", headers.getFirst(TraceId.HEADER));
            return Mono.empty();
        }).block();
    }

    @Test
    void distinguishesMissingScopeFromUnavailableAuth() throws Exception {
        var jwt = Jwt.withTokenValue("example").header("alg", "RS256").claim("scope", "openid").build();
        when(tokens.verify("example", "m4")).thenReturn(jwt).thenThrow(AdminTokens.unavailable());
        for (int expected : new int[]{403, 503}) {
            var test = exchange();
            new AdminGateway().adminAccess(tokens, json).filter(test, ignored -> fail("不应转发")).block();
            assertEquals(expected, test.getResponse().getStatusCode().value());
            var body = json.readTree(test.getResponse().getBodyAsString().block());
            assertEquals("m4", body.get("traceId").textValue());
            assertEquals(expected == 403 ? "ACCESS_DENIED" : "DEPENDENCY_UNAVAILABLE", body.get("code").textValue());
            assertTrue(body.get("data").isNull());
        }
    }

    @Test
    void productRoutesAreExactAndAnonymousDoesNotForwardCredentials() {
        var filter = new AdminGateway().catalogAccess(tokens, tokens, json);
        var req = MockServerHttpRequest.get("/api/mall/products?keyword=audio")
                .header("Cookie", "secret").header("X-Role", "ADMIN").header("Forwarded", "for=test").build();
        var publicRead = MockServerWebExchange.from(req);
        publicRead.getAttributes().put(TraceId.KEY, "m2");
        filter.filter(publicRead, downstream -> {
            assertEquals(Set.of("Accept", TraceId.HEADER), downstream.getRequest().getHeaders().keySet());
            assertEquals("keyword=audio", downstream.getRequest().getURI().getRawQuery());
            return Mono.empty();
        }).block();
        verifyNoInteractions(tokens);
        when(tokens.verify("example", "m4")).thenThrow(AdminTokens.invalid());
        var invalid = exchange("/api/mall/products/1");
        filter.filter(invalid, ignored -> fail("无效令牌不能匿名降级")).block();
        assertEquals(401, invalid.getResponse().getStatusCode().value());
        var wrong = exchange("/api/admin/products/1/status");
        filter.filter(wrong, ignored -> fail("不支持的动词")).block();
        assertEquals(405, wrong.getResponse().getStatusCode().value());
        for (String path : List.of("/api/admin/products/1/", "/api/mall/products/1/status",
                "/api/mall/products%2F1", "/api/admin/brands/../products", "/api/mall/brands")) {
            assertNull(io.fluxcore.security.CatalogRoute.match(path));
        }
        int operations = java.util.Arrays.stream(io.fluxcore.security.CatalogRoute.values())
                .mapToInt(r -> r.methods.size()).sum();
        assertEquals(14, operations);
        var search = io.fluxcore.security.CatalogRoute.match("/api/mall/search/products");
        assertTrue(search.mall());
        assertEquals(List.of("GET"), search.methods);
        assertNull(io.fluxcore.security.CatalogRoute.match("/api/admin/search/products"));
        assertNull(io.fluxcore.security.OrderRoute.match("/api/mall/search/orders/progress"));
        assertFalse(io.fluxcore.security.OrderRoute.match("/api/admin/search/orders").mall());
        assertTrue(io.fluxcore.security.OrderRoute.match("/api/mall/search/orders").mall());
    }
}
