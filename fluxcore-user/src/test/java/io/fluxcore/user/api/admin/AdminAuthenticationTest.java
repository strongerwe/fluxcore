package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.user.staff.StaffCredentialMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

import java.net.http.*;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证服务端内省结果会话版本和最新角色的授权边界。
 *
 * <p>类型：class；源文件：AdminAuthenticationTest.java</p>
 * <p>创建时间：2026-12-18 13:22:44</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class AdminAuthenticationTest {
    @Test
    void timeoutStopsBeforeDatabase(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        when(client.send(any(), any())).thenThrow(new HttpTimeoutException("never-log-this"));
        denied(503);
        verifyNoInteractions(mapper);
        verify(client).send(any(), any());
        assertTrue(output.getAll().contains("stage=user.introspect result=timeout"));
        assertFalse(output.getAll().contains("never-log-this"));
    }

    private final ObjectMapper json = new ObjectMapper();
    private final StaffCredentialMapper mapper = mock(StaffCredentialMapper.class);
    private final AdminTokens verifier = mock(AdminTokens.class);
    private final AdminAuthentication auth = new AdminAuthentication(mapper, json, verifier, "fixture");
    private final BearerTokenAuthenticationToken bearer = new BearerTokenAuthenticationToken("test");
    private final HttpClient client = mock(HttpClient.class);
    @SuppressWarnings("unchecked")
    private final HttpResponse<byte[]> response = mock(HttpResponse.class);

    @Test
    void grantOperationsRequireBothListsAndAdminAndSwitches() {
        var env = new org.springframework.mock.env.MockEnvironment();
        env.setActiveProfiles("marketing-local");
        String prefix = "fluxcore.marketing.messages.";
        var admin = new AdminIdentity("12", "staff", "员工", "ADMIN", AdminIdentity.permissionsFor("ADMIN"));
        var reader = new AdminIdentity("12", "staff", "员工", "READ_ONLY", AdminIdentity.permissionsFor("READ_ONLY"));
        env.setProperty(prefix + "operators", "12");
        env.setProperty(prefix + "requeue", "true");
        assertEquals(admin, new AdminMeController(env).me(admin, "test").getBody().data());
        env.setProperty(prefix + "enabled", "true");
        assertEquals(admin, new AdminMeController(env).me(admin, "test").getBody().data());
        env.setProperty(prefix + "readers", "12");
        var api = new AdminMeController(env);
        var permissions = api.me(reader, "test").getBody().data().permissions();
        assertEquals(true, permissions.contains("marketing-message:read"));
        assertEquals(false, permissions.contains("marketing-message:requeue"));
        assertEquals(true, api.me(admin, "test").getBody().data().permissions().contains("marketing-message:requeue"));
        env.setProperty(prefix + "requeue", "false");
        assertEquals(false, new AdminMeController(env).me(admin, "test").getBody().data().permissions().contains("marketing-message:requeue"));
    }

    @Test
    void productProfileOnlyExpandsMeAndPreservesStaffPermissions() {
        var env = new org.springframework.mock.env.MockEnvironment();
        for (String role : java.util.List.of("READ_ONLY", "ADMIN")) {
            var original = new AdminIdentity("12", "staff", "员工", role, AdminIdentity.permissionsFor(role));
            env.setActiveProfiles("staff-local");
            assertEquals(original, new AdminMeController(env).me(original, "m2").getBody().data());
            env.setActiveProfiles("staff-local", "product-local");
            var expanded = new AdminMeController(env).me(original, "m2").getBody().data().permissions();
            var expected = new java.util.ArrayList<>(original.permissions());
            expected.add("product:read");
            if (role.equals("ADMIN")) {
                expected.addAll(java.util.List.of("product:write", "product:publish"));
            }
            assertEquals(expected, expanded);
        }
    }

    private Jwt jwt(String scope) {
        return Jwt.withTokenValue("test").header("typ", "at+jwt").subject("staff:12")
                .expiresAt(Instant.ofEpochSecond(1000)).claim("session_version", 7).claim("scope", scope).build();
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        when(verifier.verify(eq("test"), any())).thenReturn(jwt("admin.access"));
        when(verifier.authClient()).thenReturn(client);
        when(client.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(json.writeValueAsBytes(Map.of("active", true,
                "client_id", AdminTokens.CLIENT, "aud", AdminTokens.AUDIENCE, "sub", "staff:12", "exp", 1000)));
    }

    private Map<String, String> staff(String role) {
        return Map.of("login", "staff_b", "displayName", "员工乙", "roleCode", role);
    }

    private void denied(int status) {
        var failure = assertThrows(OAuth2AuthenticationException.class, () -> auth.authenticate(bearer));
        assertEquals(status, AdminFailure.from(failure, true).status());
    }

    @Test
    void roleIsReadAgainAndStaleSessionRejected() throws Exception {
        when(mapper.currentStaff(12, 7)).thenReturn(staff("ADMIN")).thenReturn(staff("READ_ONLY")).thenReturn(null);
        var admin = (AdminIdentity) auth.authenticate(bearer).getPrincipal();
        assertEquals(6, admin.permissions().size());
        var reader = (AdminIdentity) auth.authenticate(bearer).getPrincipal();
        assertEquals(java.util.List.of("self:read", "staff:read"), reader.permissions());
        denied(401);
        verify(client, times(3)).send(any(), any());
    }

    @Test
    void invalidIntrospectionDoesNotQueryEmployees() throws Exception {
        when(response.body()).thenReturn(json.writeValueAsBytes(Map.of("active", false)))
                .thenReturn(json.writeValueAsBytes(Map.of("active", true, "sub", "customer:12")));
        denied(401);
        denied(401);
        when(response.statusCode()).thenReturn(401);
        denied(503);
        verifyNoInteractions(mapper);
    }

    @Test
    void scopeAndRoleAreCheckedIndependently() {
        when(mapper.currentStaff(12, 7)).thenReturn(staff("READ_ONLY")).thenReturn(staff("UNKNOWN"));
        when(verifier.verify(eq("test"), any())).thenReturn(jwt("mall.access")).thenReturn(jwt("admin.access"));
        denied(403);
        denied(403);
    }
}
