package io.fluxcore.auth.staff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * 提供认证中心登录表单和绑定当前会话的退出确认页。
 *
 * <p>类型：class；源文件：SessionPages.java</p>
 * <p>创建时间：2026-12-18 13:05:37</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Controller
@Profile("staff-local")
final class SessionPages {
    static final String ADMIN = "http://127.0.0.1:5174";
    static final String CLIENT = "fluxcore-admin-web";
    static final String CALLBACK = ADMIN + "/auth/callback";
    static final String SESSION_LOGOUT = "/connect/logout/session";
    static final String SIGNED_OUT = ADMIN + "/signed-out";
    private final StaffGrants grants;

    private final Realm realm;

    SessionPages(StaffGrants grants, Realm realm) {
        this.realm = realm;
        this.grants = grants;
    }

    private static final String USER_ICON = """
            <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="4"/>
            <path d="M4 21v-2a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v2"/></svg>
            """;

    static String page(Realm realm, String title, String content) {
        String label = realm == Realm.MALL ? "<small>FLUXCORE MALL</small>精选商城" : "<small>FLUXCORE ADMIN</small>运营管理平台";
        return """
                <!doctype html>
                <html lang="zh-CN"><head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="referrer" content="no-referrer">
                <title>%s · FluxCore</title>
                <link rel="stylesheet" href="/session/session.css">
                <script defer src="/session/session.js"></script>
                </head><body class="%s"><main>
                <aside>
                  <div class="brand"><svg viewBox="0 0 34 34" aria-hidden="true">
                    <path d="M1 13 9 2h24l-8 11zm0 14 8-11h17L14 32H1l4-5z"/>
                  </svg>FluxCore</div>
                  <img class="art" alt="" src="/session/%s.svg">
                  <div class="platform">%s</div>
                </aside>
                <section>%s</section></main></body></html>
                """.formatted(title, realm.site(), realm == Realm.MALL ? "mall" : "core", label, content);
    }

    static String notice(Realm realm, String title, String detail) {
        return page(realm, title, """
                <div class="symbol warning"><svg viewBox="0 0 24 24" aria-hidden="true">
                <circle cx="12" cy="12" r="9"/><path d="M12 7v6m0 4v-.4"/></svg></div>
                <h1>%s</h1><p role="alert">%s</p>
                <a class="primary" href="%s/">返回%s</a>
                """.formatted(HtmlUtils.htmlEscape(title), HtmlUtils.htmlEscape(realm == Realm.MALL ? detail.replace("运营后台", "商城").replace("后台", "商城") : detail), realm.origin(), realm == Realm.MALL ? "商城" : "运营后台"));
    }

    static void failure(Realm realm, HttpServletResponse response, int status, String title, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(notice(realm, title, detail));
    }

    @GetMapping(value = "/login", produces = "text/html;charset=UTF-8")
    @ResponseBody
    String login(CsrfToken csrf, @RequestParam(required = false) String error, HttpServletRequest request) {
        boolean mall = realm == Realm.MALL;
        return page(realm, mall ? "商城登录" : "员工登录", """
                <h1>欢迎回来</h1>
                <p>%s</p>
                %s
                <form method="post" action="%s/login">
                  <input type="hidden" name="_csrf" value="%s">
                  <label for="username">登录名</label>
                  <div class="field">%s
                    <input id="username" autofocus required maxlength="64" autocomplete="username"
                           autocapitalize="none" spellcheck="false" placeholder="请输入登录名" name="username">
                  </div>
                  <label for="password">密码</label>
                  <div class="field">
                    <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="4" y="10" width="16" height="11" rx="3"/>
                    <path d="M7 10V7a5 5 0 0 1 10 0v3m-5 4v3"/></svg>
                    <input id="password" required type="password" autocomplete="current-password"
                           placeholder="请输入密码" name="password">
                    <button type="button" class="eye" hidden aria-label="显示密码" aria-pressed="false" aria-controls="password">
                      <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 12Q12-3 22 12Q12 27 2 12Z"/>
                      <circle cx="12" cy="12" r="3"/><path class="strike" d="M3 3l18 18"/></svg>
                    </button>
                  </div>
                  <button class="primary" type="submit">登录
                    <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 12h16m-6-6 6 6-6 6"/></svg>
                  </button>
                </form>
                <p class="note"><svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M12 2 4 5v6q0 7 8 11 8-4 8-11V5ZM8 12l3 3 5-6"/></svg>%s</p>
                """.formatted(mall ? (request.getParameter("registered") == null ? "登录 FluxCore 商城" : "注册成功，请登录商城") : "请使用员工账号登录运营后台",
                error == null ? "" : "<p class='alert' role='alert'>账号或密码不正确，或当前不可用</p>",
                realm.prefix(), csrf.getToken(), USER_ICON,
                mall ? "<a href='/mall/register'>注册账号</a> · <a href='" + realm.origin() + "/'>返回商城</a>" : "仅限已授权员工访问"));
    }

    @PostMapping(SESSION_LOGOUT)
    void endSession(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (!java.util.Collections.list(request.getHeaders("Origin")).equals(java.util.List.of(realm.origin())) || request.getHeader("Cookie") != null
                || request.getQueryString() != null) {
            response.setStatus(403);
            return;
        }
        var headers = java.util.Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")
                || !grants.revokeAccessSession(headers.getFirst().substring(7))) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.setStatus(401);
            return;
        }
        response.setStatus(204);
    }

    @GetMapping(value = "/connect/logout", produces = "text/html;charset=UTF-8")
    @ResponseBody
    String confirm(@RequestParam("client_id") String client,
                   @RequestParam("post_logout_redirect_uri") String redirect,
                   @RequestParam String state, Authentication auth, CsrfToken csrf,
                   HttpServletRequest request, HttpServletResponse response) {
        if (!realm.client().equals(client) || !(realm.origin() + "/signed-out").equals(redirect) || !state.matches("[A-Za-z0-9._~-]{1,256}")
                || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
            response.setStatus(400);
            return notice(realm, "退出请求无效", "请返回运营后台，重新发起退出。");
        }
        var login = (StaffSession) auth.getPrincipal();
        if (!login.active(Instant.now())) {
            response.setStatus(401);
            return notice(realm, "登录已过期", "请返回运营后台重新登录。");
        }
        String challenge = UUID.randomUUID().toString();
        var session = request.getSession();
        session.setAttribute("logoutChallenge", challenge);
        session.setAttribute("logoutState", state);
        session.setAttribute("logoutPrincipal", login);
        return page(realm, "退出登录", """
                <div class="symbol"><svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M10 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h5M9 12h12m-5-5 5 5-5 5"/></svg></div>
                <h1>确认退出账号？</h1>
                <p>确认后将结束当前浏览器的登录会话。下次访问%s时，需要重新登录。</p>
                <div class="account">%s 当前账号 <span>%s</span></div>
                <form method="post" action="%s/connect/logout">
                  <input type="hidden" name="_csrf" value="%s">
                  <input type="hidden" name="challenge" value="%s">
                  <button class="primary" type="submit">确认退出</button>
                  <a class="secondary" href="%s">取消退出</a>
                </form>
                """.formatted(realm == Realm.MALL ? "商城" : "后台", USER_ICON, HtmlUtils.htmlEscape(login.loginName()), realm.prefix(), csrf.getToken(), challenge, realm.origin() + "/signed-out"));
    }

    @PostMapping("/connect/logout")
    void logout(@RequestParam String challenge, Authentication auth, HttpServletRequest request,
                HttpServletResponse response) throws IOException {
        var session = request.getSession(false);
        var login = (StaffSession) auth.getPrincipal();
        if (session == null || session.getAttribute("logoutPrincipal") != login
                || !challenge.equals(session.getAttribute("logoutChallenge")) || !login.active(Instant.now())) {
            failure(realm, response, 400, "退出未完成", "登录状态已变化，请返回运营后台确认当前账号。");
            return;
        }
        String state = (String) session.getAttribute("logoutState");
        grants.revoke(login);
        new SecurityContextLogoutHandler().logout(request, response, auth);
        response.addHeader("Set-Cookie", (realm == Realm.MALL ? "FCMALL_LOCAL=; Path=/mall" : "FCAUTH_LOCAL=; Path=/") + "; HttpOnly; SameSite=Lax; Max-Age=0");
        response.sendRedirect(realm.origin() + "/signed-out" + "?state=" + state);
    }
}
