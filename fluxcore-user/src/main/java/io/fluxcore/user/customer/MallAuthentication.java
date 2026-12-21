package io.fluxcore.user.customer;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.user.api.admin.TokenIntrospection;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.List;

import static io.fluxcore.security.AdminTokens.Domain.MALL;

/**
 * 仅接受商城访问令牌并从主库重新读取消费者本人。
 *
 * <p>类型：class；源文件：MallAuthentication.java</p>
 * <p>创建时间：2026-12-18 15:32:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local & mall-local")
public final class MallAuthentication implements AuthenticationManager, AutoCloseable {
    public record ProfileData(String id, String login, String displayName) {}

    private final AdminTokens verifier = new AdminTokens(MALL);
    private final TokenIntrospection introspection;
    private final CustomerMapper accounts;

    MallAuthentication(@Value("${FLUXCORE_USER_SETTINGS}") String path, ObjectMapper json, CustomerMapper accounts)
            throws Exception {
        this.accounts = accounts;
        String secret = Files.readString(Path.of(path).toAbsolutePath().resolveSibling("mall/user.password")).strip();
        introspection = new TokenIntrospection(json, verifier, secret, MALL);
    }

    @Override
    public Authentication authenticate(Authentication input) {
        String trace = TraceId.resolve(MDC.get(TraceId.KEY));
        var jwt = verifier.verify(((BearerTokenAuthenticationToken) input).getToken(), trace);
        AdminTokens.requireScope(jwt, MALL);
        introspection.introspect(jwt, trace);
        String id = jwt.getSubject().substring(MALL.prefix.length());
        long version = ((Number) jwt.getClaims().get("session_version")).longValue();
        try {
            var row = accounts.current(Long.parseLong(id), version);
            if (row == null) {
                throw AdminTokens.invalid();
            }
            var customer = new ProfileData(id, row.get("login"), row.get("displayName"));
            var result = UsernamePasswordAuthenticationToken.authenticated(customer, null,
                    List.of(new SimpleGrantedAuthority("customer:self")));
            result.setDetails(version);
            return result;
        } catch (DataAccessException failure) {
            throw AdminTokens.unavailable();
        }
    }

    @Override public void close() { verifier.close(); }
}
