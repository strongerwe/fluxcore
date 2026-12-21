package io.fluxcore.gateway.admin;

import com.alibaba.nacos.api.naming.NamingService;
import io.fluxcore.discovery.LocalDiscovery;
import io.fluxcore.security.AdminTokens;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR;

/**
 * 仅向专用分组内健康且端口受信的本机 User 实例转发后台请求。
 *
 * <p>类型：class；源文件：DiscoveredUserRoute.java</p>
 * <p>创建时间：2026-12-18 15:18:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class DiscoveredUserRoute implements GatewayFilter {
    private final NamingService naming;
    private final Set<Integer> ports;

    DiscoveredUserRoute(NamingService naming, Set<Integer> ports) {
        this.naming = naming;
        this.ports = Set.copyOf(ports);
        if (ports.isEmpty() || ports.stream().anyMatch(p -> p < 1 || p > 65535)) {
            throw new IllegalArgumentException("User 许可端口无效");
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return Mono.fromCallable(this::selectPort)
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofMillis(1500))
                .onErrorMap(error -> AdminTokens.unavailable())
                .flatMap(port -> {
                    URI original = exchange.getRequiredAttribute(GATEWAY_REQUEST_URL_ATTR);
                    var target = UriComponentsBuilder.fromUri(original)
                            .scheme("http").host("127.0.0.1").port(port).userInfo(null).build(true).toUri();
                    exchange.getAttributes().put(GATEWAY_REQUEST_URL_ATTR, target);
                    return chain.filter(exchange);
                });
    }

    private int selectPort() throws Exception {
        // 禁用订阅，逐次向服务端查询。忽略注册元数据中的路径、协议和主机信息。
        var eligible = naming.selectInstances("fluxcore-user", LocalDiscovery.GROUP, true, false)
                .stream().filter(i -> i.isHealthy() && i.isEnabled() && i.getWeight() > 0
                        && "127.0.0.1".equals(i.getIp()) && ports.contains(i.getPort())).toList();
        if (eligible.isEmpty()) {
            throw AdminTokens.unavailable();
        }
        return eligible.get(ThreadLocalRandom.current().nextInt(eligible.size())).getPort();
    }
}
