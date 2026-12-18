package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.user.staff.StaffCredentialMapper;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;

import static io.fluxcore.security.AdminTokens.*;

/**
 * 调用认证中心内省并在每次后台请求中核对最新员工身份。
 *
 * <p>类型：class；源文件：AdminAuthentication.java</p>
 * <p>创建时间：2026-12-18 13:20:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local")
final class AdminAuthentication implements AuthenticationManager, AutoCloseable {
    private final StaffCredentialMapper mapper;
    private final ObjectMapper json;
    private final AdminTokens verifier;
    private final String basic;

    @Autowired
    AdminAuthentication(@Value("${FLUXCORE_USER_SETTINGS}") String settings,
                        StaffCredentialMapper mapper, ObjectMapper json) throws Exception {
        this(mapper, json, new AdminTokens(),
                Files.readString(directory(settings).resolve("user-to-auth.password")).strip());
    }

    private static Path directory(String settings) {
        return Path.of(settings).toAbsolutePath().getParent();
    }

    AdminAuthentication(StaffCredentialMapper mapper, ObjectMapper json, AdminTokens verifier, String secret) {
        if (secret.isBlank()) {
            throw new IllegalArgumentException("缺少内省服务凭据");
        }
        basic = "Basic " + Base64.getEncoder().encodeToString(("fluxcore-user:" + secret).getBytes(StandardCharsets.UTF_8));
        this.verifier = verifier;
        this.mapper = mapper;
        this.json = json;
    }

    @Override
    public Authentication authenticate(Authentication input) {
        String trace = TraceId.resolve(MDC.get(TraceId.KEY));
        var jwt = verifier.verify(((BearerTokenAuthenticationToken) input).getToken(), trace);
        introspect(jwt, trace);
        String id = jwt.getSubject().substring(6);
        long version = ((Number) jwt.getClaims().get("session_version")).longValue();
        try {
            var row = StaffTiming.query("db.identity", () -> mapper.currentStaff(Long.parseLong(id), version));
            if (row == null) {
                throw invalid();
            }
            requireScope(jwt);
            String role = row.get("roleCode");
            var permissions = AdminIdentity.permissionsFor(role);
            var identity = new AdminIdentity(id, row.get("login"), row.get("displayName"), role, permissions);
            var result = UsernamePasswordAuthenticationToken.authenticated(identity, null,
                    permissions.stream().map(SimpleGrantedAuthority::new).toList());
            result.setDetails(version);
            return result;
        } catch (DataAccessException unavailable) {
            throw AdminTokens.unavailable();
        }
    }

    private void introspect(Jwt jwt, String trace) {
        var request = HttpRequest.newBuilder(URI.create(ISSUER + "/oauth2/introspect"))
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
                    || !CLIENT.equals(result.path("client_id").textValue()) || !AUDIENCE.equals(aud.textValue())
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

    @Override
    public void close() {
        verifier.close();
    }
}
