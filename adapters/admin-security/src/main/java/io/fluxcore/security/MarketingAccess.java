package io.fluxcore.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import static io.fluxcore.security.AdminTokens.*;

/**
 * 通过固定回环地址复核营销访问者及当前权限。
 *
 * <p>类型：class；源文件：MarketingAccess.java</p>
 * <p>创建时间：2026-12-21 11:59:46</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
public final class MarketingAccess {
    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(1)).build();

    private MarketingAccess() {}

    public static long verify(ObjectMapper json, MarketingRoute route, String method, String token, String trace, String subject) {
        var domain = route.mall ? Domain.MALL : Domain.STAFF;
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18082/api/" + (route.mall ? "mall" : "admin") + "/me"))
                .timeout(Duration.ofSeconds(2)).header("Authorization", token).header("X-Trace-Id", trace).build();
        try {
            var response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 401) {
                throw invalid();
            }
            if (response.statusCode() == 403) {
                throw new OAuth2AuthenticationException("access_denied");
            }
            if (response.statusCode() != 200) {
                throw unavailable();
            }
            var body = json.readTree(response.body());
            var me = body.path("data");
            var id = me.path("id").asText();
            if (!"OK".equals(body.path("code").asText()) || !id.matches("[1-9][0-9]{0,18}")) {
                throw unavailable();
            }
            if (!subject.equals(domain.prefix + id)) {
                throw invalid();
            }
            String permission = method.equals("GET") && route != MarketingRoute.RECEIPT ? "marketing:read" : "marketing:write";
            if (!route.mall && me.path("permissions").valueStream().noneMatch(p -> permission.equals(p.asText()))) {
                throw new OAuth2AuthenticationException("access_denied");
            }
            return Long.parseLong(id);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (java.io.IOException | NumberFormatException e) {
            throw unavailable();
        }
    }
}
