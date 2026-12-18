package io.fluxcore.gateway;

import io.fluxcore.common.TraceId;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证代理请求保留追踪标识且下游响应透传。
 *
 * <p>类型：class；源文件：GatewayTraceFilterTest.java</p>
 * <p>创建时间：2026-12-18 10:46:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class GatewayTraceFilterTest {
    @Test
    void forwardsOneTraceWithoutWrappingDownstreamResponse() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/proxy")
                .header(TraceId.HEADER, "original").build());
        String body = "{\"downstream\":true}";
        new GatewayTraceFilter().filter(exchange, traced -> Mono.deferContextual(ctx -> {
            assertEquals("original", ctx.get(TraceId.KEY));
            assertEquals(List.of("original"), traced.getRequest().getHeaders().get(TraceId.HEADER));
            var response = traced.getResponse();
            response.getHeaders().add(TraceId.HEADER, "downstream");
            return response.writeWith(Mono.just(response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8))));
        })).block();
        assertEquals(List.of("original"), exchange.getResponse().getHeaders().get(TraceId.HEADER));
        assertEquals(body, exchange.getResponse().getBodyAsString().block());
    }
}
