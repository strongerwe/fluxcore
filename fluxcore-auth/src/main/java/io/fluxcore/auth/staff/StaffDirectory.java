package io.fluxcore.auth.staff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * 通过独立TLS信任库向User校验员工凭据及最新会话版本。
 *
 * <p>类型：class；源文件：StaffDirectory.java</p>
 * <p>创建时间：2026-12-18 13:05:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local")
class StaffDirectory implements AutoCloseable {
    private final HttpClient client;
    private final ObjectMapper json;
    private final String basic;
    private final URI base;

    StaffDirectory(@Value("${FLUXCORE_AUTH_SETTINGS}") String path,
                   @Value("${FLUXCORE_AUTH_KEYSTORE_PASSWORD}") String password,
                   @Value("${fluxcore.user-port:18082}") int port, ObjectMapper json) throws Exception {
        Path dir = Path.of(path).toAbsolutePath().getParent();
        String secret = Files.readString(dir.resolve("auth-to-user.password")).strip();
        if (secret.isBlank()) {
            throw new IllegalStateException("未设置 User 服务凭据");
        }
        basic = "Basic " + Base64.getEncoder().encodeToString(("fluxcore-auth:" + secret).getBytes(StandardCharsets.UTF_8));
        var store = KeyStore.getInstance(dir.resolve("tls/trust.p12").toFile(), password.toCharArray());
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(null, factory.getTrustManagers(), null);
        client = HttpClient.newBuilder().sslContext(ssl).proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofMillis(500)).followRedirects(HttpClient.Redirect.NEVER).build();
        this.json = json;
        this.base = URI.create("https://user.fluxcore.test:" + port + "/internal/staff/");
    }

    StaffSession authenticate(String login, String password) {
        var result = call("authenticate", Map.of("login", login, "password", password));
        if (result == null) {
            throw new BadCredentialsException("员工凭据不可用");
        }
        var version = result.path("sessionVersion");
        String subject = result.path("sub").asText("");
        if (!subject.matches("staff:[1-9][0-9]{0,18}") || !version.isIntegralNumber()
                || !version.canConvertToLong() || version.longValue() < 0) {
            throw unavailable();
        }
        return new StaffSession(subject, version.longValue(), Instant.now());
    }

    boolean active(StaffSession session) {
        var result = call("session-check", Map.of("sub", session.getName(), "sessionVersion", session.version()));
        if (result == null || !result.path("active").isBoolean()) {
            throw unavailable();
        }
        return result.get("active").booleanValue();
    }

    private JsonNode call(String action, Map<String, ?> data) {
        try {
            var request = HttpRequest.newBuilder(base.resolve(action))
                    .timeout(Duration.ofSeconds("authenticate".equals(action) ? 3 : 1))
                    .header("Authorization", basic).header("Content-Type", "application/json")
                    .header(TraceId.HEADER, TraceId.resolve(MDC.get(TraceId.KEY)))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(data))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 401 && "authenticate".equals(action)
                    && response.headers().firstValue("WWW-Authenticate").isEmpty()) {
                return null;
            }
            if (response.statusCode() != 200) {
                throw unavailable();
            }
            return json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException e) {
            throw unavailable();
        }
    }

    private AuthenticationServiceException unavailable() {
        return new AuthenticationServiceException("员工服务不可用");
    }

    @Override
    public void close() {
        client.close();
    }
}
