package io.fluxcore.auth.staff;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.context.annotation.Profile;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按登录会话隔离授权码及访问令牌并清理过期授权。
 *
 * <p>类型：class；源文件：StaffGrants.java</p>
 * <p>创建时间：2026-12-18 13:05:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local")
final class StaffGrants implements OAuth2AuthorizationService {
    private final Map<String, OAuth2Authorization> grants = new ConcurrentHashMap<>();

    private final Realm realm;

    StaffGrants(Realm realm) {
        this.realm = realm;
    }

    static StaffSession session(OAuth2Authorization grant) {
        Authentication login = grant.getAttribute(Principal.class.getName());
        return (StaffSession) login.getPrincipal();
    }

    @Override
    public void save(OAuth2Authorization grant) {
        StaffSession login = session(grant);
        synchronized (login) {
            if (!login.active(Instant.now())) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
            }
            grants.put(grant.getId(), grant);
        }
    }

    @Override
    public void remove(OAuth2Authorization grant) {
        grants.remove(grant.getId(), grant);
    }

    void revoke(StaffSession login) {
        login.revoke();
        grants.values().removeIf(grant -> session(grant) == login);
    }

    boolean revokeAccessSession(String token) {
        var grant = findByToken(token, OAuth2TokenType.ACCESS_TOKEN);
        if (grant == null || !(realm.site() + "-web").equals(grant.getRegisteredClientId())
                || !grant.getAuthorizedScopes().contains(realm.scope())) {
            return false;
        }
        var login = session(grant);
        synchronized (login) {
            if (!login.active(Instant.now()) || grants.get(grant.getId()) != grant) {
                return false;
            }
            revoke(login);
        }
        login.invalidateBrowserSession();
        return true;
    }

    @Scheduled(fixedDelay = 60000)
    void purge() {
        grants.values().removeIf(grant -> !live(grant));
    }

    private boolean live(OAuth2Authorization grant) {
        var token = grant.getAccessToken() == null ? grant.getToken(OAuth2AuthorizationCode.class) : grant.getAccessToken();
        return token != null && token.isActive() && session(grant).active(Instant.now());
    }

    @Override
    public OAuth2Authorization findById(String id) {
        var grant = grants.get(id);
        return grant != null && live(grant) ? grant : null;
    }

    @Override
    public OAuth2Authorization findByToken(String value, OAuth2TokenType type) {
        // 内省只接受访问令牌。已兑换的授权码不再可查。
        boolean code = type != null && "code".equals(type.getValue());
        for (var grant : grants.values()) {
            if (!live(grant)) {
                remove(grant);
                continue;
            }
            if (code && grant.getAccessToken() != null) {
                continue;
            }
            var token = code
                    ? grant.getToken(OAuth2AuthorizationCode.class) : grant.getAccessToken();
            if (token != null && token.getToken().getTokenValue().equals(value)) {
                return grant;
            }
        }
        return null;
    }
}
