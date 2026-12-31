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
import io.fluxcore.security.CatalogRoute;
import io.fluxcore.security.InventoryRoute;
import io.fluxcore.security.OrderRoute;
import io.fluxcore.security.MarketingRoute;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.MallRoute;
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
 * 按端登记本人查询和人员管理路由，分别验证员工与消费者令牌。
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
        if (ME.equals(path)) {
            return List.of(HttpMethod.GET);
        }
        if (STAFF.equals(path)) {
            return List.of(HttpMethod.GET, HttpMethod.POST);
        }
        if (CHANGE.matcher(path).matches()) {
            return List.of(HttpMethod.PUT);
        }
        return List.of();
    }

    private static final String MALL_ME = "/api/mall/me";

    @Bean
    @Profile("mall-local")
    WebFilter mallAccess(@org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens verifier,
                         ObjectMapper json) {
        return access(verifier, json, true);
    }

    @Bean
    @Profile("mall-local")
    AdminTokens mallVerifier() {
        return new AdminTokens(AdminTokens.Domain.MALL);
    }

    @Bean
    @org.springframework.context.annotation.Primary
    AdminTokens gatewayVerifier() {
        return new AdminTokens();
    }

    @Bean
    RouteLocator adminRoutes(RouteLocatorBuilder builder, Optional<NamingService> naming,
                             @Value("${fluxcore.discovery.user-ports:18082}") Set<Integer> ports) {
        return routes(builder, naming, ports, false);
    }

    @Bean
    @Profile("mall-local")
    RouteLocator mallRoutes(RouteLocatorBuilder builder, Optional<NamingService> naming,
                            @Value("${fluxcore.discovery.user-ports:18082}") Set<Integer> ports) {
        return routes(builder, naming, ports, true);
    }

    private RouteLocator routes(RouteLocatorBuilder builder, Optional<NamingService> naming, Set<Integer> ports, boolean mall) {
        return builder.routes().route(mall ? "mall-me" : "admin-staff", r -> r
                .predicate(exchange -> methods(exchange.getRequest().getURI().getRawPath(), mall)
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
        return access(verifier, json, false);
    }

    @Bean
    @Profile("product-local & mall-local")
    RouteLocator catalogRoutes(RouteLocatorBuilder builder) {
        return builder.routes().route("product-catalog", r -> r.predicate(exchange -> {
            var request = exchange.getRequest();
            var route = CatalogRoute.match(request.getURI().getRawPath());
            return route != null && route.methods.contains(request.getMethod().name());
        }).filters(f -> f.removeResponseHeader("Set-Cookie")).uri("http://127.0.0.1:18083")).build();
    }

    @Bean
    @Profile("product-local & mall-local")
    WebFilter catalogAccess(AdminTokens staff,
            @org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens customers,
            ObjectMapper json) {
        return (exchange, chain) -> {
            var route = CatalogRoute.match(exchange.getRequest().getURI().getRawPath());
            if (route == null) {
                return chain.filter(exchange);
            }
            return access(route.mall() ? customers : staff, json, route.mall(), route.methods).filter(exchange, chain);
        };
    }

    @Bean
    @Profile("inventory-local & product-local & mall-local")
    RouteLocator inventoryRoutes(RouteLocatorBuilder builder) {
        return builder.routes().route("inventory", r -> r.predicate(exchange -> {
            var request = exchange.getRequest();
            var route = InventoryRoute.match(request.getURI().getRawPath());
            return route != null && route.method.equals(request.getMethod().name());
        }).filters(f -> f.removeResponseHeader("Set-Cookie")).uri("http://127.0.0.1:18084")).build();
    }

    @Bean
    @Profile("inventory-local & product-local & mall-local")
    WebFilter inventoryAccess(AdminTokens staff,
            @org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens customers,
            ObjectMapper json) {
        return (exchange, chain) -> {
            var route = InventoryRoute.match(exchange.getRequest().getURI().getRawPath());
            if (route == null) {
                return chain.filter(exchange);
            }
            return access(route.mall() ? customers : staff, json, route.mall(), List.of(route.method)).filter(exchange, chain);
        };
    }

    @Bean
    @Profile("marketing-local & mall-local")
    RouteLocator marketingRoutes(RouteLocatorBuilder builder, org.springframework.core.env.Environment env) {
        return builder.routes().route("marketing", r -> r.predicate(exchange -> {
            var req = exchange.getRequest();
            var route = MarketingRoute.match(req.getURI().getRawPath());
            return route != null && route.enabled(env) && route.methods.contains(req.getMethod().name());
        }).filters(f -> f.removeResponseHeader("Set-Cookie")).uri("http://127.0.0.1:18087")).build();
    }

    @Bean
    @Profile("marketing-local & mall-local")
    WebFilter marketingAccess(AdminTokens staff,
            @org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens customers,
            ObjectMapper json) {
        return (exchange, chain) -> {
            var route = MarketingRoute.match(exchange.getRequest().getURI().getRawPath());
            if (route == null) {
                return chain.filter(exchange);
            }
            return access(route.mall ? customers : staff, json, route.mall, route.methods).filter(exchange, chain);
        };
    }

    @Bean
    @Profile("order-local & mall-local & payment-local")
    RouteLocator paymentRoutes(RouteLocatorBuilder builder) {
        return builder.routes().route("payment-record", r -> r.predicate(exchange -> {
            var request=exchange.getRequest();
            return OrderRoute.match(request.getURI().getRawPath())==OrderRoute.PAYMENT_RECORD
                    && request.getMethod()==HttpMethod.GET;
        }).filters(f -> f.removeResponseHeader("Set-Cookie")).uri("http://127.0.0.1:18086")).build();
    }

    @Bean
    @Profile("order-local & mall-local")
    RouteLocator orderRoutes(RouteLocatorBuilder builder, org.springframework.core.env.Environment env) {
        return builder.routes().route("order", r -> r.predicate(exchange -> {
            var request = exchange.getRequest();
            var route = OrderRoute.match(request.getURI().getRawPath());
            if (route == OrderRoute.SALE_OPS && !env.matchesProfiles("after-sales-ops-local")) {
                return false;
            }
            if (route != null && route.afterSales() && !env.matchesProfiles("payment-local & fulfillment-local & after-sales-local")) {
                return false;
            }
            if (route != null && route.fulfillment() && !env.matchesProfiles("payment-local & fulfillment-local")) {
                return false;
            }
            if (route==OrderRoute.PAYMENT_RECORD || ((route==OrderRoute.CANCEL || route==OrderRoute.PAY)
                    && !env.matchesProfiles("payment-local"))) {
                return false;
            }
            return route != null && route.methods.contains(request.getMethod().name());
        }).filters(f -> f.removeResponseHeader("Set-Cookie")).uri("http://127.0.0.1:18085")).build();
    }

    @Bean
    @Profile("order-local & mall-local")
    WebFilter orderAccess(AdminTokens staff,
            @org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens customers,
            ObjectMapper json) {
        return (exchange, chain) -> {
            var route = OrderRoute.match(exchange.getRequest().getURI().getRawPath());
            if (route == null) {
                return chain.filter(exchange);
            }
            return access(route.mall() ? customers : staff, json, route.mall(), route.methods).filter(exchange, chain);
        };
    }

    @Bean
    @Profile("mall-local & address-local")
    RouteLocator addresses(RouteLocatorBuilder builder) {
        return privateRoutes(builder, false);
    }

    @Bean
    @Profile("mall-local & cart-local")
    RouteLocator cart(RouteLocatorBuilder builder) {
        return privateRoutes(builder, true);
    }

    private RouteLocator privateRoutes(RouteLocatorBuilder builder, boolean cart) {
        return builder.routes().route(cart ? "cart" : "addresses", r -> r.predicate(exchange -> {
            var req = exchange.getRequest();
            var route = MallRoute.match(req.getURI().getRawPath());
            return route != null && route.cart == cart && route.methods.contains(req.getMethod().name());
        }).filters(f -> f.removeResponseHeader("Set-Cookie"))
                .uri(cart ? "http://127.0.0.1:18088" : "http://127.0.0.1:18082")).build();
    }

    @Bean
    @Profile("mall-local & (address-local | cart-local)")
    WebFilter privateAccess(@org.springframework.beans.factory.annotation.Qualifier("mallVerifier") AdminTokens customers,
                            ObjectMapper json, org.springframework.core.env.Environment env) {
        return (exchange, chain) -> {
            var route = MallRoute.match(exchange.getRequest().getURI().getRawPath());
            if (route == null || !env.matchesProfiles(route.cart ? "cart-local" : "address-local")) {
                return chain.filter(exchange);
            }
            return access(customers, json, true, route.methods).filter(exchange, chain);
        };
    }

    private List<HttpMethod> methods(String path, boolean mall) {
        if (!mall) {
            return allowed(path);
        }
        return MALL_ME.equals(path) ? List.of(HttpMethod.GET) : List.of();
    }

    private WebFilter access(AdminTokens verifier, ObjectMapper json, boolean mall) {
        return access(verifier, json, mall, null);
    }

    private WebFilter access(AdminTokens verifier, ObjectMapper json, boolean mall, List<String> registered) {
        var domain = mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF;
        return (exchange, chain) -> {
            var request = exchange.getRequest();
            var methods = registered == null ? methods(request.getURI().getRawPath(), mall)
                    : registered.stream().map(HttpMethod::valueOf).toList();
            if (methods.isEmpty()) {
                return chain.filter(exchange);
            }
            var response = exchange.getResponse();
            if (!methods.contains(request.getMethod())) {
                response.setRawStatusCode(405);
                response.getHeaders().setAllow(new java.util.LinkedHashSet<>(methods));
                if (registered != null) {
                    response.getHeaders().set("Cache-Control", "no-store");
                    return failure(exchange, json, new AdminFailure(405, io.fluxcore.common.ApiError.INVALID_ARGUMENT, null));
                }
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
            var marketing = MarketingRoute.match(request.getURI().getRawPath());
            boolean anonymous = (marketing == null || marketing.anonymous()) && registered != null && mall && headers.isEmpty()
                    && OrderRoute.match(request.getURI().getRawPath()) == null
                    && MallRoute.match(request.getURI().getRawPath()) == null;
            return Mono.fromCallable(() -> anonymous ? "" : verify(headers, verifier, trace, domain, marketing, request.getMethod().name(), json))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(value -> {
                        boolean body = request.getHeaders().getContentLength() > 0
                                || request.getHeaders().containsKey("Transfer-Encoding");
                        if ((mall && registered == null && request.getURI().getRawQuery() != null)
                                || ((mall || registered != null) && request.getMethod() == HttpMethod.GET && body)) {
                            return failure(exchange, json, new AdminFailure(400, io.fluxcore.common.ApiError.INVALID_ARGUMENT, null));
                        }
                        var clean = request.mutate().headers(out -> {
                            out.clear();
                            var orderRoute = OrderRoute.match(request.getURI().getRawPath());
                            if (orderRoute != null && orderRoute.afterSales() && request.getMethod()==HttpMethod.POST) {
                                out.addAll("Idempotency-Key",request.getHeaders().getOrEmpty("Idempotency-Key"));
                            }
                            if (request.getMethod() != HttpMethod.GET) {
                                out.setContentType(request.getHeaders().getContentType());
                                long length = request.getHeaders().getContentLength();
                                if (length >= 0) {
                                    out.setContentLength(length);
                                }
                            }
                            if (!anonymous) {
                                out.set("Authorization", value);
                            }
                            out.set(TraceId.HEADER, trace);
                            out.setAccept(List.of(MediaType.APPLICATION_JSON));
                        }).build();
                        return chain.filter(exchange.mutate().request(clean).build());
                    })
                    .onErrorResume(OAuth2AuthenticationException.class, error ->
                            failure(exchange, json, AdminFailure.from(error, !headers.isEmpty(), domain)))
                    .onErrorResume(error -> response.isCommitted() ? Mono.error(error)
                            : failure(exchange, json, AdminFailure.from(AdminTokens.unavailable(), false)))
                    .doFinally(signal -> LOG.info("traceId={} stage=gateway.{} result={} status={} elapsedMs={}",
                            trace, mall ? "mall" : "admin", signal, response.getStatusCode() == null ? 0 : response.getStatusCode().value(),
                            (System.nanoTime() - start) / 1_000_000));
        };
    }

    private String verify(List<String> headers, AdminTokens verifier, String trace, AdminTokens.Domain domain, MarketingRoute route, String method, ObjectMapper mapper) {
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw AdminTokens.invalid();
        }
        String value = headers.getFirst();
        var jwt = verifier.verify(value.substring(7), trace);
        AdminTokens.requireScope(jwt, domain);
        if (route != null) {
            io.fluxcore.security.MarketingAccess.verify(mapper, route, method, value, trace, jwt.getSubject());
        }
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
