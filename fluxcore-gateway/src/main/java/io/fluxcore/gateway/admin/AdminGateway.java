package io.fluxcore.gateway.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import org.springframework.beans.factory.annotation.Value;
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

import java.nio.file.Path;
import java.util.List;

/**
 * 只转发已登记的后台本人查询并在网关独立验证员工令牌。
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
    private static final String ME = "/api/admin/me";

    @Bean
    AdminTokens gatewayVerifier(@Value("${FLUXCORE_TLS_DIR}") Path dir) throws Exception {
        return new AdminTokens(dir.resolve("auth.pem"));
    }

    @Bean
    RouteLocator adminRoutes(RouteLocatorBuilder builder) {
        return builder.routes().route("admin-me", r -> r
                .predicate(exchange -> ME.equals(exchange.getRequest().getURI().getRawPath()))
                .and().method(HttpMethod.GET)
                .filters(f -> f.removeResponseHeader("Set-Cookie"))
                .uri("https://user.fluxcore.test:18082")).build();
    }

    @Bean
    WebFilter adminAccess(AdminTokens verifier, ObjectMapper json) {
        return (exchange, chain) -> {
            var request = exchange.getRequest();
            if (!ME.equals(request.getURI().getRawPath())) {
                return chain.filter(exchange);
            }
            var response = exchange.getResponse();
            if (request.getMethod() != HttpMethod.GET) {
                response.setRawStatusCode(405);
                response.getHeaders().set("Allow", "GET");
                return response.setComplete();
            }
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
                            out.set("Authorization", value);
                            out.set(TraceId.HEADER, trace);
                            out.setAccept(List.of(MediaType.APPLICATION_JSON));
                        }).build();
                        return chain.filter(exchange.mutate().request(clean).build());
                    })
                    .onErrorResume(OAuth2AuthenticationException.class, error ->
                            failure(exchange, json, AdminFailure.from(error, !headers.isEmpty())))
                    .onErrorResume(error -> response.isCommitted() ? Mono.error(error)
                            : failure(exchange, json, AdminFailure.from(AdminTokens.unavailable(), false)));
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
