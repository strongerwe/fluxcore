package io.fluxcore.auth.staff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

/**
 * 托管商城注册表单，限制本机提交频率并将资料交给消费者目录。
 *
 * <p>类型：class；源文件：Registration.java</p>
 * <p>创建时间：2026-12-18 15:29:25</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestController
@Profile("mall-context")
final class Registration {
    private final StaffDirectory directory;
    private int count;
    private long deadline;

    Registration(StaffDirectory directory) { this.directory = directory; }

    @GetMapping(value = "/register", produces = "text/html;charset=UTF-8")
    String form(CsrfToken csrf) {
        return SessionPages.page(Realm.MALL, "注册商城账号", """
                <h1>创建商城账号</h1>
                <p>登录名使用 3–64 位字母、数字、下划线或短横线</p>
                <form method="post" action="/mall/register">
                  <input type="hidden" name="_csrf" value="%s">
                  <label for="login">登录名</label>
                  <div class="field"><input id="login" name="login" required autofocus autocomplete="username"
                    pattern="[a-zA-Z0-9_\\-]{3,64}" placeholder="设置登录名"></div>
                  <label for="displayName">昵称</label>
                  <div class="field"><input id="displayName" name="displayName" required maxlength="64"
                    autocomplete="nickname" placeholder="商城中显示的名字"></div>
                  <label for="password">密码</label>
                  <div class="field"><input id="password" name="password" required type="password"
                    autocomplete="new-password" minlength="15" maxlength="256" placeholder="15–128 个字符，避免常见弱密码"></div>
                  <button class="primary" type="submit">创建账号</button>
                </form>
                <p class="note"><a href="/mall/login">已有账号，返回登录</a></p>
                """.formatted(csrf.getToken()));
    }

    private synchronized boolean allowed() {
        long now = System.currentTimeMillis();
        if (now >= deadline) {
            deadline = now + 60_000;
            count = 0;
        }
        return count++ < 10;
    }

    @PostMapping(value = "/register", consumes = "application/x-www-form-urlencoded")
    void register(@RequestParam String login, @RequestParam String displayName, @RequestParam String password,
                  HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!allowed()) {
            response.setHeader("Retry-After", "60");
            SessionPages.failure(Realm.MALL, response, 429, "注册过于频繁", "请等待一分钟再试。");
            return;
        }
        try {
            if (request.getQueryString() != null || request.getParameterMap().size() != 4
                    || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
                throw new BadCredentialsException("无效表单");
            }
            directory.register(login, displayName, password);
            response.sendRedirect("/mall/login?registered");
        } catch (BadCredentialsException invalid) {
            SessionPages.failure(Realm.MALL, response, 400, "注册未完成", "请检查登录名、昵称和密码强度。");
        } catch (LockedException conflict) {
            SessionPages.failure(Realm.MALL, response, 409, "注册未完成", "请更换登录名或尝试登录。");
        } catch (AuthenticationServiceException failure) {
            SessionPages.failure(Realm.MALL, response, 503, "注册结果未确认", "请稍后先尝试登录，避免重复提交。");
        }
    }
}
