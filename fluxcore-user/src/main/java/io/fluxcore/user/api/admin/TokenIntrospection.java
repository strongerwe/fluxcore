package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import org.springframework.security.oauth2.jwt.Jwt;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static io.fluxcore.security.AdminTokens.*;

/**
 * 向对应身份域逐次内省并核对主体、客户端、受众和到期时间。
 *
 * <p>类型：class；源文件：TokenIntrospection.java</p>
 * <p>创建时间：2026-12-18 15:32:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public final class TokenIntrospection {
    private final ObjectMapper json;
    private final AdminTokens verifier;
    private final String basic;
    private final Domain domain;

    public TokenIntrospection(ObjectMapper json, AdminTokens verifier, String secret, Domain domain) {
        if (secret.isBlank()) {
            throw new IllegalArgumentException("缺少内省服务凭据");
        }
        this.domain = domain;
        this.verifier = verifier;
        this.json = json;
        basic = "Basic " + Base64.getEncoder().encodeToString((domain.service + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    public void introspect(Jwt jwt, String trace) {
        var request = HttpRequest.newBuilder(URI.create(domain.issuer + "/oauth2/introspect"))
                .timeout(Duration.ofSeconds(1)).header(TraceId.HEADER, trace)
                .header("Authorization", basic).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("token=" + URLEncoder.encode(jwt.getTokenValue(), StandardCharsets.UTF_8)))
                .build();
        long start = System.nanoTime();
        String outcome = "io_error";
        try {
            var reply = verifier.authClient().send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (reply.statusCode() != 200) {
                outcome = "http_" + reply.statusCode();
                throw unavailable();
            }
            outcome = "invalid_response";
            JsonNode result = json.readTree(reply.body());
            if (result == null || !result.path("active").isBoolean()) {
                throw unavailable();
            }
            if (!result.get("active").booleanValue()) {
                outcome = "inactive";
                throw invalid();
            }
            var aud = result.path("aud");
            if (aud.isArray() && aud.size() == 1) {
                aud = aud.get(0);
            }
            if (!jwt.getSubject().equals(result.path("sub").textValue())
                    || !domain.client.equals(result.path("client_id").textValue()) || !domain.audience.equals(aud.textValue())
                    || !result.path("exp").isIntegralNumber()
                    || jwt.getExpiresAt().getEpochSecond() != result.get("exp").longValue()) {
                throw invalid();
            }
            outcome = "ok";
        } catch (HttpTimeoutException timeout) {
            outcome = "timeout";
            throw unavailable();
        } catch (java.net.ConnectException failure) {
            outcome = "connect_error";
            throw unavailable();
        } catch (InterruptedException interrupted) {
            outcome = "interrupted";
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException error) {
            throw unavailable();
        } finally {
            StaffTiming.finish(trace, "user.introspect", outcome, start);
        }
    }

}
