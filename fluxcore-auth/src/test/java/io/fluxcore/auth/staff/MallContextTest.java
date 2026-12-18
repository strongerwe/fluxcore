package io.fluxcore.auth.staff;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.*;
import java.net.http.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证同一端口的两套发现文档、公钥和浏览器会话相互隔离。
 *
 * <p>类型：class；源文件：MallContextTest.java</p>
 * <p>创建时间：2026-12-18 15:29:40</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"staff-local", "mall-local"})
@EnabledIfEnvironmentVariable(named = "FLUXCORE_MALL_TEST", matches = "true")
class MallContextTest {
    @LocalServerPort int port;

    private HttpResponse<String> get(HttpClient browser, String path) throws Exception {
        return browser.send(HttpRequest.newBuilder(URI.create("http://[::1]:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rejectsExtraFieldsAndLimitsRepeatedRegistration() throws Exception {
        try (var client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(new CookieManager()).build()) {
            var form = get(client, "/mall/register");
            var field = java.util.regex.Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(form.body());
            assertTrue(field.find());
            String data = "_csrf=" + URLEncoder.encode(field.group(1), java.nio.charset.StandardCharsets.UTF_8)
                    + "&login=example&displayName=sample&password=invalid&role=ADMIN";
            var request = HttpRequest.newBuilder(form.uri())
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(data)).build();
            for (int i = 0; i < 10; i++) {
                assertEquals(400, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
            }
            var blocked = client.send(request, HttpResponse.BodyHandlers.discarding());
            assertEquals(429, blocked.statusCode());
            assertEquals("60", blocked.headers().firstValue("Retry-After").orElseThrow());
        }
    }

    @Test
    void isolatedSessionsAndDiscovery() throws Exception {
        try (var client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(new CookieManager()).build()) {
            for (Realm realm : new Realm[]{Realm.ADMIN, Realm.MALL}) {
                var metadata = get(client, realm.prefix() + "/.well-known/openid-configuration");
                assertEquals(200, metadata.statusCode());
                var doc = new ObjectMapper().readTree(metadata.body());
                assertEquals(realm.issuer(), doc.path("issuer").asText());
                assertEquals(realm.issuer() + "/oauth2/token", doc.path("token_endpoint").asText());
                var login = get(client, realm.prefix() + "/login");
                assertEquals(200, login.statusCode());
                var cookie = login.headers().firstValue("Set-Cookie").orElseThrow();
                assertTrue(cookie.startsWith(realm == Realm.ADMIN ? "FCAUTH_LOCAL=" : "FCMALL_LOCAL="));
                assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Lax"));
                assertTrue(cookie.contains(realm == Realm.ADMIN ? "Path=/;" : "Path=/mall;"));
            }
            assertNotEquals(get(client, "/oauth2/jwks").body(), get(client, "/mall/oauth2/jwks").body());
            assertEquals(403, client.send(HttpRequest.newBuilder(URI.create("http://[::1]:" + port + "/mall/register"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding()).statusCode());
        }
    }
}
