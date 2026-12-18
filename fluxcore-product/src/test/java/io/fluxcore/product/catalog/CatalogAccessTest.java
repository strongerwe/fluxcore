package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.CatalogRoute;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证匿名边界、同端本人查询、提交复核和异常拒绝。
 *
 * <p>类型：class；源文件：CatalogAccessTest.java</p>
 * <p>创建时间：2026-12-18 17:24:47</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class CatalogAccessTest {
    private final AdminTokens staff = mock(AdminTokens.class);
    private final AdminTokens mall = mock(AdminTokens.class);
    private final HttpClient http = mock(HttpClient.class);
    private final CatalogAccess access = new CatalogAccess(new ObjectMapper(), staff, mall, http);
    private final List<String> bearer = List.of("Bearer fixture");

    private Jwt token(String subject, String scope) {
        return Jwt.withTokenValue("fixture").header("alg", "RS256").subject(subject).claim("scope", scope).build();
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<HttpResponse<byte[]>> profile(String id, String permission) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(("""
                {"code":"OK","data":{"id":"%s","permissions":["%s"]}}
                """).formatted(id, permission).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return CompletableFuture.completedFuture(response);
    }

    private void denied(int status, Runnable action) {
        var error = assertThrows(OAuth2AuthenticationException.class, action::run);
        assertEquals(status, AdminFailure.from(error, true).status());
    }

    @Test
    void anonymousOnlyForPublicReads() {
        assertNull(access.authorize(CatalogRoute.MALL_LIST, "GET", List.of(), "trace"));
        denied(401, () -> access.authorize(CatalogRoute.PRODUCT, "GET", List.of(), "trace"));
        denied(401, () -> access.authorize(CatalogRoute.MALL_LIST, "GET", List.of(""), "trace"));
        denied(401, () -> access.authorize(CatalogRoute.MALL_LIST, "PUT", List.of(), "trace"));
        verifyNoInteractions(http, mall, staff);
    }

    @Test
    void credentialedMallUsesCustomerIdentityAndRejectsInvalidTokens() {
        when(mall.verify("fixture", "trace")).thenReturn(token("customer:5", "mall.access"))
                .thenThrow(AdminTokens.invalid());
        var result = profile("5", "customer:self");
        when(http.sendAsync(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any()))
                .thenReturn(result);
        access.authorize(CatalogRoute.MALL_DETAIL, "GET", bearer, "trace");
        verify(http).sendAsync(argThat(req -> req.uri().toString().equals("http://127.0.0.1:18082/api/mall/me")
                && req.headers().firstValue("X-Trace-Id").orElseThrow().equals("trace")
                && req.headers().firstValue("Authorization").orElseThrow().equals(bearer.getFirst())), any());
        denied(401, () -> access.authorize(CatalogRoute.MALL_DETAIL, "GET", bearer, "trace"));
        verifyNoInteractions(staff);
    }

    @Test
    @SuppressWarnings("unchecked")
    void permissionMustStillExistAndSubjectMustMatch() throws Exception {
        when(staff.verify("fixture", "trace")).thenReturn(token("staff:8", "admin.access"));
        var ok = profile("8", "product:publish");
        var reader = profile("8", "product:read");
        var wrong = profile("7", "product:publish");
        CompletableFuture<HttpResponse<byte[]>> timeout = mock(CompletableFuture.class);
        when(timeout.get(1500, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException());
        when(http.sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any()))
                .thenReturn(ok).thenReturn(reader).thenReturn(wrong).thenReturn(timeout);
        var actor = access.authorize(CatalogRoute.STATUS, "PUT", bearer, "trace");
        denied(403, actor.recheck());
        denied(503, actor.recheck());
        denied(503, actor.recheck());
        verify(timeout).cancel(true);
    }
}
