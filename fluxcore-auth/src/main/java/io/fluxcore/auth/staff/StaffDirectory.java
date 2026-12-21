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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * 通过本机回环地址向 User 校验员工凭据及最新会话版本。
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
    private final Realm realm;

    StaffDirectory(@Value("${FLUXCORE_AUTH_SETTINGS}") String path,
                   @Value("${fluxcore.user-port:18082}") int port, ObjectMapper json, Realm realm) throws Exception {
        this.realm = realm;
        Path dir = Path.of(path).toAbsolutePath().getParent();
        String secret = Files.readString(dir.resolve(realm == Realm.MALL ? "mall/auth.password" : "auth-to-user.password")).strip();
        if (secret.isBlank()) {
            throw new IllegalStateException("未设置 User 服务凭据");
        }
        basic = "Basic " + Base64.getEncoder().encodeToString((realm.service("auth") + ":" + secret).getBytes(StandardCharsets.UTF_8));
        client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofMillis(500)).followRedirects(HttpClient.Redirect.NEVER).build();
        this.json = json;
        this.base = URI.create("http://127.0.0.1:" + port + "/internal/" + realm.subject() + "/");
    }

    StaffSession authenticate(String login, String password) {
        var result = call("authenticate", Map.of("login", login, "password", password));
        if (result == null) {
            throw new BadCredentialsException("员工凭据不可用");
        }
        var version = result.path("sessionVersion");
        String subject = result.path("sub").asText("");
        if (!subject.matches(realm.subject() + ":[1-9][0-9]{0,18}") || !version.isIntegralNumber()
                || !version.canConvertToLong() || version.longValue() < 0) {
            throw unavailable();
        }
        return new StaffSession(subject, login, version.longValue(), Instant.now());
    }

    boolean active(StaffSession session) {
        var result = call("session-check", Map.of("sub", session.getName(), "sessionVersion", session.version()));
        if (result == null || !result.path("active").isBoolean()) {
            throw unavailable();
        }
        return result.get("active").booleanValue();
    }

    void register(String login, String displayName, String password) {
        if (realm != Realm.MALL) {
            throw unavailable();
        }
        var result = call("register", Map.of("login", login, "displayName", displayName, "password", password));
        if (result == null || !result.path("created").asBoolean(false)) {
            throw unavailable();
        }
    }

    private JsonNode call(String action, Map<String, ?> data) {
        try {
            var request = HttpRequest.newBuilder(base.resolve(action))
                    .timeout(Duration.ofSeconds("session-check".equals(action) ? 1 : 3))
                    .header("Authorization", basic).header("Content-Type", "application/json")
                    .header(TraceId.HEADER, TraceId.resolve(MDC.get(TraceId.KEY)))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(data))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 401 && "authenticate".equals(action)
                    && response.headers().firstValue("WWW-Authenticate").isEmpty()) {
                return null;
            }
            if ("register".equals(action)) {
                if (response.statusCode() == 409) {
                    throw new org.springframework.security.authentication.LockedException("注册不可用");
                }
                if (response.statusCode() == 400) {
                    throw new BadCredentialsException("注册资料无效");
                }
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
