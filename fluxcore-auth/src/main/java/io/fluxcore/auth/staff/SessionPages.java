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
    static final String SIGNED_OUT = ADMIN + "/signed-out";
    private final StaffGrants grants;

    SessionPages(StaffGrants grants) {
        this.grants = grants;
    }

    @GetMapping(value = "/login", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    String login(CsrfToken csrf, @RequestParam(required = false) String error) {
        return """
                <!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>FluxCore 员工登录</title>
                <h1>FluxCore 员工登录</h1><p role="alert">%s</p>
                <form method="post" action="/login">
                <input type="hidden" name="_csrf" value="%s">
                <label>登录名 <input autofocus required maxlength="64" autocomplete="username" name="username"></label>
                <label>密码 <input required type="password" autocomplete="current-password" name="password"></label>
                <button>登录</button></form></html>
                """.formatted(error == null ? "" : "账号或密码不正确，或当前不可用", csrf.getToken());
    }

    @GetMapping(value = "/connect/logout", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    String confirm(@RequestParam("client_id") String client,
                   @RequestParam("post_logout_redirect_uri") String redirect,
                   @RequestParam String state, Authentication auth, CsrfToken csrf,
                   HttpServletRequest request, HttpServletResponse response) {
        if (!CLIENT.equals(client) || !SIGNED_OUT.equals(redirect) || !state.matches("[A-Za-z0-9._~-]{1,256}")
                || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
            response.setStatus(400);
            return "退出请求无效";
        }
        var login = (StaffSession) auth.getPrincipal();
        if (!login.active(Instant.now())) {
            response.setStatus(401);
            return "登录已过期";
        }
        String challenge = UUID.randomUUID().toString();
        var session = request.getSession();
        session.setAttribute("logoutChallenge", challenge);
        session.setAttribute("logoutState", state);
        session.setAttribute("logoutPrincipal", login);
        return """
                <!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>退出后台</title>
                <h1>确认退出账号 %s？</h1><form method="post" action="/connect/logout">
                <input type="hidden" name="_csrf" value="%s">
                <input type="hidden" name="challenge" value="%s">
                <button>确认退出</button></form></html>
                """.formatted(HtmlUtils.htmlEscape(login.getName()), csrf.getToken(), challenge);
    }

    @PostMapping("/connect/logout")
    void logout(@RequestParam String challenge, Authentication auth, HttpServletRequest request,
                HttpServletResponse response) throws IOException {
        var session = request.getSession(false);
        var login = (StaffSession) auth.getPrincipal();
        if (session == null || session.getAttribute("logoutPrincipal") != login
                || !challenge.equals(session.getAttribute("logoutChallenge")) || !login.active(Instant.now())) {
            response.setStatus(400);
            return;
        }
        String state = (String) session.getAttribute("logoutState");
        grants.revoke(login);
        new SecurityContextLogoutHandler().logout(request, response, auth);
        response.addHeader("Set-Cookie", "__Host-FCAUTH=; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age=0");
        response.sendRedirect(SIGNED_OUT + "?state=" + state);
    }
}
