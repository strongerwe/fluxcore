package io.fluxcore.gateway;

import io.fluxcore.common.TraceId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * 将网关追踪标识传递给响应、下游请求和Reactor上下文。
 *
 * <p>类型：class；源文件：GatewayTraceFilter.java</p>
 * <p>创建时间：2026-12-18 10:45:18</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class GatewayTraceFilter implements WebFilter {
    private static final Logger LOG = LoggerFactory.getLogger(GatewayTraceFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var request = exchange.getRequest();
        String id = TraceId.resolve(request.getHeaders().getFirst(TraceId.HEADER));
        exchange.getAttributes().put(TraceId.KEY, id);
        var response = exchange.getResponse();
        response.getHeaders().set(TraceId.HEADER, id);
        response.beforeCommit(() -> {
            response.getHeaders().set(TraceId.HEADER, id);
            return Mono.empty();
        });
        LOG.info("method={} traceId={}", request.getMethod(), id);
        var traced = exchange.mutate().request(builder -> builder.headers(h -> h.set(TraceId.HEADER, id))).build();
        return chain.filter(traced).contextWrite(context -> context.put(TraceId.KEY, id));
    }
}
