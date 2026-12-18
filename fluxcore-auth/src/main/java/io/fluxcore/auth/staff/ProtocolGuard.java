package io.fluxcore.auth.staff;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;


/**
 * 限定授权协议入口并在复用会话及兑换授权码前复核员工状态。
 *
 * <p>类型：class；源文件：ProtocolGuard.java</p>
 * <p>创建时间：2026-12-18 13:05:58</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class ProtocolGuard extends OncePerRequestFilter {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ProtocolGuard.class);
    private final StaffGrants grants;
    private final StaffDirectory directory;

    private final Realm realm;

    ProtocolGuard(StaffGrants grants, StaffDirectory directory, Realm realm) {
        this.realm = realm;
        this.grants = grants;
        this.directory = directory;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String path = request.getServletPath();
        if (!"/oauth2/introspect".equals(path)) {
            handle(request, response, chain, path);
            return;
        }
        long start = System.nanoTime();
        boolean completed = false;
        try {
            handle(request, response, chain, path);
            completed = true;
        } finally {
            LOG.info("traceId={} stage=auth.introspect result={} status={} elapsedMs={}",
                    request.getAttribute(io.fluxcore.common.TraceId.KEY), completed ? "complete" : "error",
                    response.getStatus(), (System.nanoTime() - start) / 1_000_000);
        }
    }

    private void handle(HttpServletRequest request, HttpServletResponse response, FilterChain chain, String path)
            throws IOException, ServletException {
        if ("OPTIONS".equals(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        if (!request.getServerName().equals("[::1]")
                || request.getServerPort() != request.getLocalPort()
                || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
            error(response, 400, "invalid_request");
            return;
        }
        try {
            switch (path) {
                case "/oauth2/authorize" -> {
                    if (!validRequest(request)) {
                        error(response, 400, "invalid_request");
                        return;
                    }
                    var auth = SecurityContextHolder.getContext().getAuthentication();
                    if (auth != null && auth.getPrincipal() instanceof StaffSession login) {
                        if (!eligible(login)) {
                            grants.revoke(login);
                            request.getSession().invalidate();
                            SecurityContextHolder.clearContext();
                        } else if ("?1".equals(request.getHeader("Sec-Fetch-User"))) {
                            login.interact(Instant.now());
                        }
                    }
                }
                case "/oauth2/token" -> {
                    exchange(request, response, chain);
                    return;
                }
                case "/oauth2/introspect" -> {
                    if (!form(request) || request.getHeader("Origin") != null
                            || request.getHeader("Authorization") == null
                            || !request.getHeader("Authorization").startsWith("Basic ")) {
                        error(response, 401, "invalid_client");
                        return;
                    }
                }
                default -> {
                    if (!"GET".equals(request.getMethod())) {
                        error(response, 405, "invalid_request");
                        return;
                    }
                }
            }
            chain.doFilter(request, response);
        } catch (AuthenticationServiceException failure) {
            error(response, 503, "temporarily_unavailable");
        }
    }

    private static boolean form(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && request.getQueryString() == null
                && request.getContentType() != null
                && "application/x-www-form-urlencoded".equalsIgnoreCase(request.getContentType().split(";")[0]);
    }

    private boolean validRequest(HttpServletRequest r) {
        var scopes = r.getParameter("scope");
        String challenge = r.getParameter("code_challenge");
        return "GET".equals(r.getMethod()) && realm.client().equals(r.getParameter("client_id"))
                && realm.callback().equals(r.getParameter("redirect_uri")) && "code".equals(r.getParameter("response_type"))
                && scopes != null && Arrays.asList(scopes.split(" ")).containsAll(Set.of("openid", realm.scope()))
                && "S256".equals(r.getParameter("code_challenge_method"))
                && challenge != null && challenge.matches("[a-zA-Z0-9_-]{43}")
                && r.getParameter("state") != null && !r.getParameter("state").isBlank()
                && r.getParameter("nonce") != null && !r.getParameter("nonce").isBlank();
    }

    private boolean eligible(StaffSession session) {
        return session.active(Instant.now()) && directory.active(session);
    }

    private void exchange(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!form(request) || request.getHeader("Authorization") != null
                || !realm.client().equals(request.getParameter("client_id"))
                || !"authorization_code".equals(request.getParameter("grant_type"))
                || !realm.callback().equals(request.getParameter("redirect_uri"))
                || request.getParameter("code_verifier") == null
                || !request.getParameter("code_verifier").matches("[A-Za-z0-9._~-]{43,128}")) {
            error(response, 400, "invalid_request");
            return;
        }
        var grant = grants.findByToken(request.getParameter("code"), new OAuth2TokenType("code"));
        if (grant == null) {
            error(response, 400, "invalid_grant");
            return;
        }
        var login = StaffGrants.session(grant);
        if (!eligible(login)) {
            grants.revoke(login);
            error(response, 400, "invalid_grant");
            return;
        }
        // 同一授权码只有一个线程能进入换码。其他会话与注销不需等待远程查询。
        synchronized (grant) {
            if (grants.findById(grant.getId()) != grant) {
                error(response, 400, "invalid_grant");
                return;
            }
            chain.doFilter(request, response);
        }
    }

    private void error(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write("{\"error\":\"" + code + "\"}");
    }
}
