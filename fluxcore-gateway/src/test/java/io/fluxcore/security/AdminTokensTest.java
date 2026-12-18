package io.fluxcore.security;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import java.net.http.*;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import static io.fluxcore.security.AdminTokens.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 使用临时签名密钥验证双端身份及公钥刷新规则。
 *
 * <p>类型：class；源文件：AdminTokensTest.java</p>
 * <p>创建时间：2026-12-18 13:22:17</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class AdminTokensTest {
    private final HttpClient client = mock(HttpClient.class);
    private final AdminTokens verifier = new AdminTokens(client);
    private RSAKey key;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void prepare() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("current").generate();
        HttpResponse<String> keys = mock(HttpResponse.class);
        when(keys.statusCode()).thenReturn(200);
        when(keys.body()).thenReturn(new JWKSet(key.toPublicJWK()).toString());
        when(client.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(keys);
    }

    private String sign(String kid, Consumer<JWTClaimsSet.Builder> customize) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("staff:42").audience(AUDIENCE)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(600))).jwtID("example")
                .claim("client_id", CLIENT).claim("session_version", 0).claim("scope", List.of("admin.access"));
        customize.accept(claims);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType("at+jwt")).keyID(kid).build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private void rejected(Consumer<JWTClaimsSet.Builder> customize) throws Exception {
        var token = sign("current", customize);
        var failure = assertThrows(OAuth2AuthenticationException.class, () -> verifier.verify(token, "trace"));
        assertEquals(401, AdminFailure.from(failure, true).status());
    }

    @Test
    void rejectsValidSignaturesWithInvalidClaims() throws Exception {
        rejected(c -> c.issuer("https://other.invalid"));
        rejected(c -> c.audience("fluxcore-mall-api"));
        rejected(c -> c.audience(List.of(AUDIENCE, "fluxcore-mall-api")));
        rejected(c -> c.claim("client_id", "fluxcore-mall-web"));
        rejected(c -> c.subject("customer:42"));
        rejected(c -> c.subject("staff:9223372036854775808"));
        rejected(c -> c.claim("session_version", -1));
        rejected(c -> c.claim("session_version", 0.5));
        rejected(c -> c.notBeforeTime(Date.from(Instant.now().plusSeconds(90))));
        rejected(c -> c.issueTime(Date.from(Instant.now().minusSeconds(600)))
                .expirationTime(Date.from(Instant.now().minusSeconds(100))));
    }

    @Test
    void scopeRequiredAndUnknownKeyRefreshLimited() throws Exception {
        var token = sign("current", c -> c.claim("scope", "openid mall.access"));
        var jwt = verifier.verify(token, "trace");
        var failure = assertThrows(OAuth2AuthenticationException.class, () -> requireScope(jwt));
        assertEquals(403, AdminFailure.from(failure, true).status());
        var unknown = sign("unknown", c -> {});
        assertThrows(OAuth2AuthenticationException.class, () -> verifier.verify(unknown, "trace"));
        assertThrows(OAuth2AuthenticationException.class, () -> verifier.verify(unknown, "trace"));
        verify(client, times(1)).send(any(), any());
    }
}
