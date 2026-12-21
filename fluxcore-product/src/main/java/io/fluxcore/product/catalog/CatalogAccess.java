package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.CatalogRoute;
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
 * 独立验签并向固定的同端本人接口复核主体和实时商品权限。
 *
 * <p>类型：class；源文件：CatalogAccess.java</p>
 * <p>创建时间：2026-12-18 17:21:58</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("product-local")
final class CatalogAccess implements AutoCloseable {
    record Actor(long id, String trace, Runnable recheck) {}

    private final ObjectMapper json;
    private final AdminTokens staff;
    private final AdminTokens customer;
    private final HttpClient http;

    @Autowired
    CatalogAccess(ObjectMapper json) {
        this(json, new AdminTokens(), new AdminTokens(Domain.MALL),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500))
                        .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build());
    }

    CatalogAccess(ObjectMapper json, AdminTokens staff, AdminTokens customer, HttpClient http) {
        this.json = json;
        this.staff = staff;
        this.customer = customer;
        this.http = http;
    }

    Actor authorize(CatalogRoute route, String method, List<String> headers, String trace) {
        if (!route.methods.contains(method)) {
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
                .timeout(Duration.ofMillis(1500)).header("Authorization", bearer)
                .header(TraceId.HEADER, trace).GET().build();
        String permission = route.mall() ? null : route.permission(method);
        Runnable check = () -> confirm(request, id, permission);
        check.run();
        return new Actor(Long.parseLong(id), trace, check);
    }

    private void confirm(HttpRequest request, String id, String permission) {
        // 限制整个响应的等待时间，避免持有数据库锁时无限等待正文。
        var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = pending.get(1500, TimeUnit.MILLISECONDS);
            if (response.statusCode() == 401) {
                throw invalid();
            }
            if (response.statusCode() == 403) {
                throw new OAuth2AuthenticationException("access_denied");
            }
            if (response.statusCode() != 200) {
                throw unavailable();
            }
            JsonNode root = json.readTree(response.body());
            if (root == null || !"OK".equals(root.path("code").textValue())) {
                throw unavailable();
            }
            JsonNode profile = root.path("data");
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
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (TimeoutException | ExecutionException | IOException e) {
            pending.cancel(true);
            throw unavailable();
        }
    }

    @Override
    public void close() {
        staff.close();
        customer.close();
        http.close();
    }
}
