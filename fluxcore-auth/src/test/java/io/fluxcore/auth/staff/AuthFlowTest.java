package io.fluxcore.auth.staff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import io.fluxcore.auth.AuthApplication;

import static org.mockito.Mockito.*;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;

import static io.fluxcore.auth.staff.SessionPages.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 用独立浏览器会话验证真实员工登录换码内省与注销。
 *
 * <p>类型：class；源文件：AuthFlowTest.java</p>
 * <p>创建时间：2026-12-18 13:08:33</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("staff-local")
@EnabledIfEnvironmentVariable(named = "FLUXCORE_AUTH_SETTINGS", matches = ".+")
class AuthFlowTest {
    @LocalServerPort int port;
    @MockitoSpyBean StaffDirectory directory;
    private final ObjectMapper json = new ObjectMapper();
    private final String verifier = UUID.randomUUID().toString().repeat(2);
    private URI base;
    private HttpClient api;
    private String basic;
    private String password;

    @BeforeEach
    void prepare() throws Exception {
        Path dir = Path.of(System.getenv("FLUXCORE_AUTH_SETTINGS")).toAbsolutePath().getParent();
        base = URI.create("http://[::1]:" + port);
        assertTrue(InetAddress.getByName(base.getHost()).isLoopbackAddress());
        api = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
        password = Files.readString(dir.resolve("local-admin.password")).strip();
        basic = "Basic " + Base64.getEncoder().encodeToString(("fluxcore-user:"
                + Files.readString(dir.resolve("user-to-auth.password")).strip()).getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void close() {
        if (api != null) {
            api.close();
        }
    }

    private HttpClient browser() {
        return HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .cookieHandler(new CookieManager()).build();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String field(String form, String name) {
        var match = Pattern.compile("name=\"" + name + "\" value=\"([^\"]+)\"").matcher(form);
        assertTrue(match.find(), "表单字段缺失 " + name);
        return match.group(1);
    }

    private HttpResponse<String> get(HttpClient browser, String path, int status) throws Exception {
        var result = browser.send(HttpRequest.newBuilder(base.resolve(path)).header("Accept","text/html").build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(status, result.statusCode(), "GET " + base.resolve(path).getPath());
        return result;
    }

    private HttpResponse<String> post(HttpClient browser, String path, String form, int status) throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form));
        if (path.equals("/oauth2/introspect")) {
            request.header("Authorization", basic);
        }
        if (path.equals("/oauth2/token")) {
            request.header("Origin", ADMIN);
        }
        var result = browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, result.statusCode(), "POST " + path);
        return result;
    }

    private String authorize() throws Exception {
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        return "/oauth2/authorize?response_type=code&client_id=" + CLIENT + "&redirect_uri=" + enc(CALLBACK)
                + "&scope=openid%20admin.access&state=start&nonce=example&code_challenge_method=S256&code_challenge=" + challenge;
    }

    private String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location").orElseThrow();
    }

    private String code(HttpClient browser, boolean login) throws Exception {
        var response = get(browser, authorize(), 302);
        if (login) {
            String form = get(browser, location(response), 200).body();
            var result = post(browser, "/login", "username=local_admin&password=" + enc(password)
                    + "&_csrf=" + enc(field(form,"_csrf")), 302);
            assertTrue(location(result).contains("/oauth2/authorize"));
            response = get(browser, location(result), 302);
        }
        String redirect = location(response);
        assertTrue(redirect.startsWith(CALLBACK + "?") && redirect.contains("state=start"));
        var match = Pattern.compile("[?&]code=([^&]+)").matcher(redirect);
        assertTrue(match.find());
        return match.group(1);
    }

    private JsonNode exchange(String code, String proof, int expected) throws Exception {
        var result = post(api, "/oauth2/token", "grant_type=authorization_code&client_id=" + CLIENT
                + "&code=" + code + "&redirect_uri=" + enc(CALLBACK) + "&code_verifier=" + proof, expected);
        assertEquals(ADMIN, result.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        return json.readTree(result.body());
    }

    private JsonNode inspect(String token) throws Exception {
        return json.readTree(post(api, "/oauth2/introspect", "token=" + enc(token), 200).body());
    }

    @Test
    void sessionPagesUseOnlyLocalResources() throws Exception {
        try (var browser = browser()) {
            var login = get(browser, "/login?error", 200);
            assertTrue(login.body().contains("账号或密码不正确"));
            assertTrue(login.body().contains("autocomplete=\"current-password\""));
            assertTrue(login.headers().firstValue("Content-Security-Policy").orElseThrow()
                    .contains("script-src 'self'"));
            for (String file : List.of("session.css", "session.js", "core.svg")) {
                assertTrue(login.body().contains("/session/" + file));
                assertFalse(get(browser, "/session/" + file, 200).body().isBlank());
            }
            get(browser, "/session/other.js", 401);
            assertTrue(get(browser, "/connect/logout", 401).body().contains("登录已过期"));
        }
    }

    @Test
    void dialogLogoutOnlyRevokesTheBearerSession() throws Exception {
        try (var first = browser(); var other = browser()) {
            String one = exchange(code(first, true), verifier, 200).get("access_token").asText();
            var tokens = exchange(code(first, false), verifier, 200);
            String two = tokens.get("access_token").asText();
            String pending = code(first, false);
            String independent = exchange(code(other, true), verifier, 200).get("access_token").asText();
            var request = HttpRequest.newBuilder(base.resolve(SESSION_LOGOUT)).POST(HttpRequest.BodyPublishers.noBody());
            var discard = HttpResponse.BodyHandlers.discarding();
            request.header("Origin", ADMIN);
            assertEquals(401, api.send(request.build(), discard).statusCode());
            request.setHeader("Authorization", "Bearer " + tokens.get("id_token").asText());
            assertEquals(401, api.send(request.build(), discard).statusCode());
            request.setHeader("Authorization", "Bearer " + one);
            assertEquals(403, first.send(request.build(), discard).statusCode());
            request.setHeader("Origin", "http://127.0.0.1:5173");
            assertEquals(403, api.send(request.build(), discard).statusCode());
            assertTrue(inspect(one).path("active").asBoolean());
            request.setHeader("Origin", ADMIN);
            var result = api.send(request.build(), discard);
            assertEquals(204, result.statusCode());
            assertEquals(ADMIN, result.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
            assertEquals(401, api.send(request.build(), discard).statusCode());
            assertFalse(inspect(one).path("active").asBoolean());
            assertFalse(inspect(two).path("active").asBoolean());
            exchange(pending, verifier, 400);
            assertTrue(inspect(independent).path("active").asBoolean());
            assertTrue(location(get(first, authorize(), 302)).endsWith("/login"));
        }
    }

    @Test
    void sameSessionRevokedOtherDeviceUnaffected() throws Exception {
        try (var first = browser(); var second = browser()) {
            var discovery = json.readTree(get(api, "/.well-known/openid-configuration", 200).body());
            assertEquals("http://[::1]:18081", discovery.path("issuer").asText());
            assertFalse(discovery.has("userinfo_endpoint"));
            assertEquals("authorization_code", discovery.get("grant_types_supported").get(0).asText());
            assertEquals(1, discovery.get("grant_types_supported").size());
            var keys = JWKSet.parse(get(api, "/oauth2/jwks", 200).body());
            assertFalse(keys.getKeys().getFirst().isPrivate());
            String initial = code(first, true);
            var response = exchange(initial, verifier, 200);
            assertFalse(response.has("refresh_token"));
            String one = response.get("access_token").asText();
            var jwt = SignedJWT.parse(one);
            var key = keys.getKeyByKeyId(jwt.getHeader().getKeyID()).toRSAKey();
            assertTrue(jwt.verify(new RSASSAVerifier(key)));
            assertEquals("at+jwt", jwt.getHeader().getType().toString());
            var claims = jwt.getJWTClaimsSet();
            assertEquals(List.of("fluxcore-admin-api"), claims.getAudience());
            assertEquals(CLIENT, claims.getStringClaim("client_id"));
            assertTrue(claims.getSubject().startsWith("staff:"));
            assertNotNull(claims.getLongClaim("session_version"));
            assertFalse(claims.getClaims().containsKey("role"));
            var id = SignedJWT.parse(response.get("id_token").asText());
            assertTrue(id.verify(new RSASSAVerifier(key)));
            assertEquals("example", id.getJWTClaimsSet().getStringClaim("nonce"));
            assertEquals(List.of(CLIENT), id.getJWTClaimsSet().getAudience());
            assertFalse(inspect(id.serialize()).get("active").asBoolean());
            exchange(initial, verifier, 400);
            String two = exchange(code(first, false), verifier, 200).get("access_token").asText();
            String pending = code(first, false);
            String other = exchange(code(second, true), verifier, 200).get("access_token").asText();
            var active = inspect(one);
            assertTrue(active.get("active").asBoolean());
            assertEquals(CLIENT, active.get("client_id").asText());
            assertEquals(claims.getSubject(), active.get("sub").asText());
            assertTrue(active.has("aud") && active.has("exp"));
            assertNotNull(claims.getJWTID());
            assertEquals(600, (claims.getExpirationTime().getTime() - claims.getIssueTime().getTime()) / 1000);
            assertTrue(inspect(two).get("active").asBoolean());
            String logout = "/connect/logout?client_id=" + CLIENT + "&post_logout_redirect_uri=" + enc(SIGNED_OUT) + "&state=end";
            get(first, logout.replace("5174", "5173"), 400);
            String page = get(first, logout, 200).body();
            assertTrue(page.contains("local_admin"));
            assertTrue(page.contains("确认退出") && page.contains("取消退出"));
            assertTrue(post(first, "/connect/logout", "challenge=test", 403).body().contains("请求已失效"));
            var result = post(first, "/connect/logout", "_csrf=" + enc(field(page, "_csrf"))
                    + "&challenge=" + enc(field(page, "challenge")), 302);
            assertEquals(SIGNED_OUT + "?state=end", location(result));
            assertFalse(inspect(one).get("active").asBoolean());
            assertFalse(inspect(two).get("active").asBoolean());
            exchange(pending, verifier, 400);
            assertTrue(inspect(other).get("active").asBoolean());
        }
    }

    @Test
    void rejectsWrongCallbackAndProof() throws Exception {
        try (var browser = browser()) {
            get(browser, authorize().replace("5174", "5173"), 400);
            get(browser, authorize().replace("S256", "plain"), 400);
            get(browser, authorize().replace("&nonce=example", ""), 400);
            exchange(code(browser, true), "x".repeat(64), 400);
        }
    }

    @Test
    void oneCodeHasOneWinnerAndIntrospectionIsPrivate() throws Exception {
        try (var browser = browser()) {
            String value = code(browser, true);
            var request = HttpRequest.newBuilder(base.resolve("/oauth2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("grant_type=authorization_code&client_id=" + CLIENT
                            + "&code=" + value + "&redirect_uri=" + enc(CALLBACK) + "&code_verifier=" + verifier))
                    .build();
            var first = api.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            var second = api.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            var replies = List.of(first.join(), second.join());
            assertEquals(List.of(200, 400), replies.stream().map(HttpResponse::statusCode).sorted().toList());
            var success = replies.stream().filter(r -> r.statusCode() == 200).findFirst().orElseThrow();
            String token = json.readTree(success.body()).get("access_token").asText();
            assertTrue(inspect(token).get("active").asBoolean());
            for (String credential : List.of("Bearer " + token, "Basic YTpi")) {
                var untrusted = HttpRequest.newBuilder(base.resolve("/oauth2/introspect"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Authorization", credential)
                        .POST(HttpRequest.BodyPublishers.ofString("token=" + enc(token))).build();
                assertEquals(401, api.send(untrusted, HttpResponse.BodyHandlers.discarding()).statusCode());
            }
        }
    }

    @Test
    void closedWhenDirectoryUnavailable() throws Exception {
        try (var browser = browser()) {
            String form = get(browser, "/login", 200).body();
            doThrow(new AuthenticationServiceException("unavailable")).when(directory).authenticate(any(), any());
            post(browser, "/login", "username=test&password=unavailable&_csrf=" + enc(field(form, "_csrf")), 503);
        }
    }

    @Test
    void refusesExchangeAfterDisableOrOutage() throws Exception {
        try (var browser = browser()) {
            String initial = code(browser, true);
            String pending = code(browser, false);
            String token = exchange(initial, verifier, 200).get("access_token").asText();
            doThrow(new AuthenticationServiceException("unavailable")).doReturn(false).when(directory).active(any());
            exchange(pending, verifier, 503);
            exchange(pending, verifier, 400);
            assertFalse(inspect(token).get("active").asBoolean());
        }
    }

    @Test
    void replacementServerDoesNotRecognizePreviousGrants() throws Exception {
        try (var browser = browser()) {
            String token = exchange(code(browser, true), verifier, 200).get("access_token").asText();
            String pending = code(browser, false);
            try (var replacement = new SpringApplicationBuilder(AuthApplication.class)
                    .profiles("staff-local").run("--server.port=0")) {
                int newPort = ((ServletWebServerApplicationContext) replacement).getWebServer().getPort();
                base = URI.create("http://[::1]:" + newPort);
                assertFalse(inspect(token).get("active").asBoolean());
                exchange(pending, verifier, 400);
                assertTrue(location(get(browser, authorize(), 302)).endsWith("/login"));
                var keys = JWKSet.parse(get(api, "/oauth2/jwks", 200).body());
                assertNull(keys.getKeyByKeyId(SignedJWT.parse(token).getHeader().getKeyID()));
            }
        }
    }

    @Test
    void limitsInvalidLogin() throws Exception {
        try (var browser = browser()) {
            String form = get(browser, "/login", 200).body();
            String attempt = "username=missing_case&password=" + enc(UUID.randomUUID().toString())
                    + "&_csrf=" + enc(field(form, "_csrf"));
            for (int n = 0; n < 5; n++) {
                assertTrue(location(post(browser, "/login", attempt, 302)).endsWith("/login?error"));
            }
            var limited = post(browser, "/login", attempt, 429);
            assertEquals("600", limited.headers().firstValue("Retry-After").orElseThrow());
            assertTrue(limited.body().contains("600 秒"));
        }
    }

    @Test
    void unavailableMachineReviewReturns503() throws Exception {
        try (var machines = mockConstruction(MachineSecretEncoder.class, (encoder, context) ->
                doThrow(new AuthenticationServiceException("review timeout")).when(encoder).matches(any(), any()));
             var server = new SpringApplicationBuilder(AuthApplication.class).profiles("staff-local")
                     .run("--server.port=0", "--fluxcore.auth.machine-secret.early-review-enabled=true")) {
            base = URI.create("http://[::1]:" + ((ServletWebServerApplicationContext) server).getWebServer().getPort());
            var result = post(api, "/oauth2/introspect", "token=invalid", 503);
            assertEquals("temporarily_unavailable", json.readTree(result.body()).path("error").asText());
            verify(machines.constructed().getFirst()).matches(any(), any());
        }
    }
}
