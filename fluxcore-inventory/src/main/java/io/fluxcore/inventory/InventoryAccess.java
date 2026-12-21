package io.fluxcore.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.InventoryRoute;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static io.fluxcore.security.AdminTokens.*;

/**
 * 独立验签并向固定的同端本人接口复核主体和实时库存权限和 SKU 归属。
 *
 * <p>类型：class；源文件：InventoryAccess.java</p>
 * <p>创建时间：2026-12-19 10:30:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@Component
@Profile("inventory-local")
final class InventoryAccess implements AutoCloseable {
    record Actor(long id, String trace, Runnable recheck) {}

    private final ObjectMapper json;
    private final AdminTokens staff;
    private final AdminTokens customer;
    private final HttpClient http;

    @Autowired
    InventoryAccess(ObjectMapper json) {
        this(json, new AdminTokens(), new AdminTokens(Domain.MALL),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500))
                        .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build());
    }

    InventoryAccess(ObjectMapper json, AdminTokens staff, AdminTokens customer, HttpClient http) {
        this.json = json;
        this.staff = staff;
        this.customer = customer;
        this.http = http;
    }

    Actor authorize(InventoryRoute route, String method, List<String> headers, String trace) {
        if (!route.method.equals(method)) {
            throw invalid();
        }
        if (route.mall() && headers.isEmpty()) {
            return null;
        }
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw invalid();
        }
        String bearer = headers.getFirst();
        var domain = route.mall() ? Domain.MALL : Domain.STAFF;
        var jwt = (route.mall() ? customer : staff).verify(bearer.substring(7), trace);
        requireScope(jwt, domain);
        String id = jwt.getSubject().substring(domain.prefix.length());
        String path = route.mall() ? "/api/mall/me" : "/api/admin/me";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18082" + path))
                .timeout(Duration.ofMillis(500)).header("Authorization", bearer)
                .header(TraceId.HEADER, trace).GET().build();
        String permission = route.mall() ? null : route.permission();
        Runnable check = () -> confirm(request, id, permission);
        check.run();
        return new Actor(Long.parseLong(id), trace, check);
    }

    void verifySku(long product, long sku, String bearer, String trace) {
        String path = bearer == null ? "/api/mall/products/" : "/api/admin/products/";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18083" + path + product))
                .timeout(Duration.ofMillis(500)).header(TraceId.HEADER, trace);
        if (bearer != null) {
            request.header("Authorization", bearer);
        }
        var detail = fetch(request.GET().build(), true);
        if (!Long.toString(product).equals(detail.path("id").textValue()) || !detail.path("skus").isArray()) {
            throw unavailable();
        }
        for (var item : detail.path("skus")) {
            if (Long.toString(sku).equals(item.path("id").textValue())) {
                return;
            }
        }
        throw new StockProblem(404,"PRODUCT_NOT_FOUND");
    }

    private JsonNode fetch(HttpRequest request, boolean product) {
        // 限制整个响应的等待时间，避免持有数据库锁时无限等待正文。
        var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = pending.get(500, TimeUnit.MILLISECONDS);
            if (response.statusCode() == 401) {
                throw invalid();
            }
            if (response.statusCode() == 403) {
                throw new OAuth2AuthenticationException("access_denied");
            }
            if (product && response.statusCode() == 404) {
                throw new StockProblem(404,"PRODUCT_NOT_FOUND");
            }
            if (response.statusCode() != 200) {
                throw unavailable();
            }
            JsonNode root = json.readTree(response.body());
            if (root == null || !"OK".equals(root.path("code").textValue())) {
                throw unavailable();
            }
            return root.path("data");
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (TimeoutException | ExecutionException | IOException e) {
            pending.cancel(true);
            throw unavailable();
        }
    }

    private void confirm(HttpRequest request, String id, String permission) {
        JsonNode profile = fetch(request, false);
        if (!id.equals(profile.path("id").textValue())) {
            throw unavailable();
        }
        if (permission != null) {
            var permissions = profile.path("permissions");
            if (!permissions.isArray()) {
                throw unavailable();
            }
            boolean allowed = false;
            for (var entry : permissions) {
                if (!entry.isTextual()) {
                    throw unavailable();
                }
                if (permission.equals(entry.textValue())) {
                    allowed = true;
                }
            }
            if (!allowed) {
                throw new OAuth2AuthenticationException("access_denied");
            }
        }
    }

    @Override
    public void close() {
        staff.close();
        customer.close();
        http.close();
    }
}
