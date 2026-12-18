package io.fluxcore.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import io.fluxcore.common.TraceId;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * 使用固定认证中心的公钥验证指定身份域的访问令牌并限制未知密钥刷新。
 *
 * <p>类型：class；源文件：AdminTokens.java</p>
 * <p>创建时间：2026-12-18 13:19:38</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public final class AdminTokens implements AutoCloseable {
    public static final String ISSUER = "http://[::1]:18081";
    public static final String CLIENT = "fluxcore-admin-web";
    public static final String AUDIENCE = "fluxcore-admin-api";
    public enum Domain {
        STAFF(ISSUER, CLIENT, AUDIENCE, "staff:", "admin.access", "fluxcore-user"),
        MALL(ISSUER + "/mall", "fluxcore-mall-web", "fluxcore-mall-api", "customer:", "mall.access", "fluxcore-mall-user");

        public final String issuer, client, audience, prefix, scope, service;

        Domain(String issuer, String client, String audience, String prefix, String scope, String service) {
            this.issuer = issuer;
            this.client = client;
            this.audience = audience;
            this.prefix = prefix;
            this.scope = scope;
            this.service = service;
        }
    }

    private final Domain domain;
    private final HttpClient http;
    private final Map<String, JwtDecoder> keys = new HashMap<>();
    private Instant refreshAfter = Instant.MIN;
    private Instant expires = Instant.MIN;
    private boolean failed;

    public AdminTokens() {
        this(Domain.STAFF);
    }

    public AdminTokens(Domain domain) {
        this(domain, HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofMillis(500)).followRedirects(HttpClient.Redirect.NEVER).build());
    }

    AdminTokens(HttpClient http) {
        this(Domain.STAFF, http);
    }

    private AdminTokens(Domain domain, HttpClient http) {
        this.domain = domain;
        this.http = http;
    }

    public Jwt verify(String token, String traceId) {
        if (token == null || token.length() > 8192) {
            throw invalid();
        }
        try {
            var header = SignedJWT.parse(token).getHeader();
            if (!JWSAlgorithm.RS256.equals(header.getAlgorithm()) || !"at+jwt".equals(String.valueOf(header.getType()))
                    || header.getKeyID() == null || header.getKeyID().isBlank()) {
                throw invalid();
            }
            Jwt jwt = decoder(header.getKeyID(), traceId).decode(token);
            var issued = jwt.getIssuedAt();
            var expiry = jwt.getExpiresAt();
            Object version = jwt.getClaims().get("session_version");
            if (!domain.issuer.equals(jwt.getClaimAsString("iss")) || !List.of(domain.audience).equals(jwt.getAudience())
                    || !domain.client.equals(jwt.getClaimAsString("client_id"))
                    || jwt.getSubject() == null || !jwt.getSubject().matches(domain.prefix + "[1-9][0-9]{0,18}")
                    || Long.parseLong(jwt.getSubject().substring(domain.prefix.length())) < 1
                    || !(version instanceof Long || version instanceof Integer) || ((Number) version).longValue() < 0
                    || issued == null || issued.isAfter(Instant.now().plusSeconds(30))
                    || expiry == null || !expiry.isAfter(issued) || jwt.getId() == null || jwt.getId().isBlank()) {
                throw invalid();
            }
            return jwt;
        } catch (OAuth2AuthenticationException e) {
            throw e;
        } catch (java.text.ParseException | RuntimeException invalidToken) {
            throw invalid();
        }
    }

    public static void requireScope(Jwt jwt) {
        requireScope(jwt, Domain.STAFF);
    }

    public static void requireScope(Jwt jwt, Domain domain) {
        Object scope = jwt.getClaims().get("scope");
        boolean granted = scope instanceof Collection<?> entries ? entries.contains(domain.scope)
                : scope instanceof String text && Arrays.asList(text.split(" ")).contains(domain.scope);
        if (!granted) {
            throw new OAuth2AuthenticationException("insufficient_scope");
        }
    }

    private synchronized JwtDecoder decoder(String kid, String traceId) {
        Instant now = Instant.now();
        if (now.isBefore(expires) && keys.containsKey(kid)) {
            return keys.get(kid);
        }
        if (now.isBefore(refreshAfter)) {
            throw failed ? unavailable() : invalid();
        }
        refreshAfter = now.plusSeconds(1);
        failed = true;
        var request = HttpRequest.newBuilder(URI.create(domain.issuer + "/oauth2/jwks"))
                .header(TraceId.HEADER, traceId).timeout(Duration.ofSeconds(2)).GET().build();
        try {
            var result = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (result.statusCode() != 200) {
                throw unavailable();
            }
            Map<String, JwtDecoder> refreshed = new HashMap<>();
            for (var key : JWKSet.parse(result.body()).getKeys()) {
                if (!(key instanceof com.nimbusds.jose.jwk.RSAKey rsa) || rsa.isPrivate() || rsa.getKeyID() == null) {
                    throw unavailable();
                }
                var decoder = NimbusJwtDecoder.withPublicKey(rsa.toRSAPublicKey()).validateType(false).build();
                decoder.setJwtValidator(new JwtTimestampValidator(Duration.ofSeconds(30)));
                refreshed.put(rsa.getKeyID(), decoder);
            }
            if (refreshed.isEmpty()) {
                throw unavailable();
            }
            keys.clear();
            keys.putAll(refreshed);
            expires = now.plusSeconds(300);
            failed = false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException | java.text.ParseException | com.nimbusds.jose.JOSEException e) {
            throw unavailable();
        }
        if (!keys.containsKey(kid)) {
            throw invalid();
        }
        return keys.get(kid);
    }

    public static OAuth2AuthenticationException invalid() {
        return new OAuth2AuthenticationException("invalid_token");
    }

    public static OAuth2AuthenticationException unavailable() {
        return new OAuth2AuthenticationException("temporarily_unavailable");
    }

    @Override
    public void close() {
        http.close();
    }

    public HttpClient authClient() {
        return http;
    }
}
