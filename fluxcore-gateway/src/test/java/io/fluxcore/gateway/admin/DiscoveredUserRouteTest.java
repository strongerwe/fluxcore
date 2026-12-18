package io.fluxcore.gateway.admin;

import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.fluxcore.discovery.LocalDiscovery;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR;

/**
 * 验证后台服务选址、路径保持、异常拒绝与恢复。
 *
 * <p>类型：class；源文件：DiscoveredUserRouteTest.java</p>
 * <p>创建时间：2026-12-18 15:18:51</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class DiscoveredUserRouteTest {
    private Instance instance(String ip, int port) {
        Instance row = new Instance();
        row.setIp(ip);
        row.setPort(port);
        row.setMetadata(Map.of("url", "http://example.invalid/other"));
        return row;
    }

    @Test
    void refusesUnsafeInstancesThenRecoversWithoutRetrying() throws Exception {
        var client = mock(NamingService.class);
        var route = new DiscoveredUserRoute(client, Set.of(18082, 19082));
        var allowed = instance("127.0.0.1", 19082);
        var disabled = instance("127.0.0.1", 18082);
        disabled.setEnabled(false);
        var unhealthy = instance("127.0.0.1", 18082);
        unhealthy.setHealthy(false);
        when(client.selectInstances("fluxcore-user", LocalDiscovery.GROUP, true, false))
                .thenReturn(List.of())
                .thenThrow(new IllegalStateException())
                .thenReturn(List.of(disabled, unhealthy, instance("127.0.0.1", 18081), instance("192.0.2.1", 18082)))
                .thenReturn(List.of(allowed));
        var request = MockServerHttpRequest.get("/api/admin/staff?page=2").build();
        var exchange = MockServerWebExchange.from(request);
        var original = URI.create("http://fluxcore-user.invalid/api/admin/staff?page=2");
        exchange.getAttributes().put(GATEWAY_REQUEST_URL_ATTR, original);
        for (int attempt = 0; attempt < 3; attempt++) {
            var failure = assertThrows(OAuth2AuthenticationException.class,
                    () -> route.filter(exchange, ignored -> fail("拒绝转发")).block(Duration.ofSeconds(3)));
            assertEquals("temporarily_unavailable", failure.getError().getErrorCode());
            assertEquals(original, exchange.getAttribute(GATEWAY_REQUEST_URL_ATTR));
        }
        AtomicInteger forwarded = new AtomicInteger();
        route.filter(exchange, downstream -> {
            assertEquals(URI.create("http://127.0.0.1:19082/api/admin/staff?page=2"),
                    downstream.getAttribute(GATEWAY_REQUEST_URL_ATTR));
            forwarded.incrementAndGet();
            return Mono.empty();
        }).block(Duration.ofSeconds(3));
        assertEquals(1, forwarded.get());
        verify(client, times(4)).selectInstances("fluxcore-user", LocalDiscovery.GROUP, true, false);
    }
}
