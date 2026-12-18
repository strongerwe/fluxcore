package io.fluxcore.user.api.admin;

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
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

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
    private final AdminTokens verifier;
    private final TokenIntrospection introspection;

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
        introspection = new TokenIntrospection(json, verifier, secret, Domain.STAFF);
        this.verifier = verifier;
        this.mapper = mapper;
    }

    @Override
    public Authentication authenticate(Authentication input) {
        String trace = TraceId.resolve(MDC.get(TraceId.KEY));
        var jwt = verifier.verify(((BearerTokenAuthenticationToken) input).getToken(), trace);
        introspection.introspect(jwt, trace);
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

    @Override
    public void close() {
        verifier.close();
    }
}
