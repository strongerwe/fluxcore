package io.fluxcore.gateway.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.alibaba.nacos.api.naming.NamingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.RouteToRequestUrlFilter;
import java.util.Optional;
import java.util.Set;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * 只转发已登记的后台本人查询与人员管理请求并在网关独立验证员工令牌。
 *
 * <p>类型：class；源文件：AdminGateway.java</p>
 * <p>创建时间：2026-12-18 13:20:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local")
class AdminGateway {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AdminGateway.class);
    private static final String ME = "/api/admin/me";

    private static final String STAFF = "/api/admin/staff";
    private static final java.util.regex.Pattern CHANGE =
            java.util.regex.Pattern.compile(STAFF + "/[a-zA-Z0-9_-]+/(profile|role|status)");

    static List<HttpMethod> allowed(String path) {
        if (ME.equals(path)) return List.of(HttpMethod.GET);
        if (STAFF.equals(path)) return List.of(HttpMethod.GET, HttpMethod.POST);
        if (CHANGE.matcher(path).matches()) return List.of(HttpMethod.PUT);
        return List.of();
    }

    @Bean
    AdminTokens gatewayVerifier() {
        return new AdminTokens();
    }

    @Bean
    RouteLocator adminRoutes(RouteLocatorBuilder builder, Optional<NamingService> naming,
                             @Value("${fluxcore.discovery.user-ports:18082}") Set<Integer> ports) {
        return builder.routes().route("admin-staff", r -> r
                .predicate(exchange -> allowed(exchange.getRequest().getURI().getRawPath())
                        .contains(exchange.getRequest().getMethod()))
                .filters(f -> {
                    f.removeResponseHeader("Set-Cookie");
                    naming.ifPresent(client -> f.filter(new DiscoveredUserRoute(client, ports),
                            RouteToRequestUrlFilter.ROUTE_TO_URL_FILTER_ORDER + 1));
                    return f;
                })
                .uri(naming.isPresent() ? "http://fluxcore-user.invalid" : "http://127.0.0.1:18082")).build();
    }

    @Bean
    WebFilter adminAccess(AdminTokens verifier, ObjectMapper json) {
        return (exchange, chain) -> {
            var request = exchange.getRequest();
            var methods = allowed(request.getURI().getRawPath());
            if (methods.isEmpty()) {
                return chain.filter(exchange);
            }
            var response = exchange.getResponse();
            if (!methods.contains(request.getMethod())) {
                response.setRawStatusCode(405);
                response.getHeaders().setAllow(new java.util.LinkedHashSet<>(methods));
                return response.setComplete();
            }
            long start = System.nanoTime();
            String trace = exchange.getRequiredAttribute(TraceId.KEY);
            var headers = request.getHeaders().getOrEmpty("Authorization");
            response.beforeCommit(() -> {
                response.getHeaders().set("Cache-Control", "no-store");
                response.getHeaders().remove("Set-Cookie");
                return Mono.empty();
            });
            // 公钥缓存未命中时需访问 Auth，避免在 Netty 事件循环执行阻塞操作。
            return Mono.fromCallable(() -> verify(headers, verifier, trace))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(value -> {
                        var clean = request.mutate().headers(out -> {
                            out.clear();
                            if (request.getMethod() != HttpMethod.GET) {
                                out.setContentType(request.getHeaders().getContentType());
                                long length = request.getHeaders().getContentLength();
                                if (length >= 0) out.setContentLength(length);
                            }
                            out.set("Authorization", value);
                            out.set(TraceId.HEADER, trace);
                            out.setAccept(List.of(MediaType.APPLICATION_JSON));
                        }).build();
                        return chain.filter(exchange.mutate().request(clean).build());
                    })
                    .onErrorResume(OAuth2AuthenticationException.class, error ->
                            failure(exchange, json, AdminFailure.from(error, !headers.isEmpty())))
                    .onErrorResume(error -> response.isCommitted() ? Mono.error(error)
                            : failure(exchange, json, AdminFailure.from(AdminTokens.unavailable(), false)))
                    .doFinally(signal -> LOG.info("traceId={} stage=gateway.admin result={} status={} elapsedMs={}",
                            trace, signal, response.getStatusCode() == null ? 0 : response.getStatusCode().value(),
                            (System.nanoTime() - start) / 1_000_000));
        };
    }

    private String verify(List<String> headers, AdminTokens verifier, String trace) {
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw AdminTokens.invalid();
        }
        String value = headers.getFirst();
        var jwt = verifier.verify(value.substring(7), trace);
        AdminTokens.requireScope(jwt);
        return value;
    }

    private Mono<Void> failure(ServerWebExchange exchange, ObjectMapper json, AdminFailure failure) {
        var response = exchange.getResponse();
        response.setRawStatusCode(failure.status());
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        if (failure.challenge() != null) {
            response.getHeaders().set("WWW-Authenticate", failure.challenge());
        }
        return Mono.fromCallable(() -> json.writeValueAsBytes(ApiResponse.failure(failure.error(),
                        exchange.getRequiredAttribute(TraceId.KEY))))
                .flatMap(bytes -> response.writeWith(Mono.just(response.bufferFactory().wrap(bytes))));
    }
}
