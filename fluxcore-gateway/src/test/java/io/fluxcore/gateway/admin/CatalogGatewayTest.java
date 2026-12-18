package io.fluxcore.gateway.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.context.ActiveProfiles;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 加载真实网关配置核对每个商品路由的目标及方法限制。
 *
 * <p>类型：class；源文件：CatalogGatewayTest.java</p>
 * <p>创建时间：2026-12-18 17:27:56</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles({"staff-local", "mall-local", "product-local"})
class CatalogGatewayTest {
    @Autowired @Qualifier("catalogRoutes") RouteLocator routes;

    @Test
    void mountedAtProductOnly() {
        var route = routes.getRoutes().single().block();
        assertNotNull(route);
        assertEquals("http://127.0.0.1:18083", route.getUri().toString());
        for (String path : List.of("GET admin/categories", "POST admin/categories", "PUT admin/categories/1",
                "GET admin/brands", "POST admin/brands", "PUT admin/brands/1",
                "GET admin/products", "POST admin/products", "GET admin/products/1",
                "PUT admin/products/1", "PUT admin/products/1/status", "GET mall/products", "GET mall/products/1",
                "!GET admin/me", "!GET mall/me", "!POST mall/products", "!PUT admin/products/1/role")) {
            var pieces = path.replace("!", "").split(" ");
            var request = MockServerHttpRequest.method(HttpMethod.valueOf(pieces[0]), "/api/" + pieces[1]).build();
            var matched = Mono.from(route.getPredicate().apply(MockServerWebExchange.from(request))).block();
            assertEquals(!path.startsWith("!"), matched, path);
        }
    }
}
