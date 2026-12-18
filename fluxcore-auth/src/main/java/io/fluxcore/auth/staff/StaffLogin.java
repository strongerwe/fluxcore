package io.fluxcore.auth.staff;

import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 使用受限的登录失败计数器和员工目录验证员工登录。
 *
 * <p>类型：class；源文件：StaffLogin.java</p>
 * <p>创建时间：2026-12-18 13:05:37</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local")
final class StaffLogin implements AuthenticationProvider {
    static final String LIMITED = "登录尝试过多";
    private static final long WINDOW = Duration.ofMinutes(10).toMillis();
    private final Map<String, Integer> attempts = new HashMap<>();
    private final StaffDirectory directory;
    private final Clock clock = Clock.systemUTC();
    private long reset = clock.millis() + WINDOW;

    StaffLogin(StaffDirectory directory) {
        this.directory = directory;
    }

    @Override
    public Authentication authenticate(Authentication input) {
        String source = ((WebAuthenticationDetails) input.getDetails()).getRemoteAddress();
        String name = input.getName().strip();
        if (name.length() > 64) {
            name = "";
        }
        String key = source + "/" + name.toLowerCase(Locale.ROOT);
        reserve(source, key);
        try {
            var session = directory.authenticate(name, (String) input.getCredentials());
            synchronized (this) {
                attempts.remove(key);
            }
            return UsernamePasswordAuthenticationToken.authenticated(session, null, List.of());
        } catch (AuthenticationServiceException failure) {
            synchronized (this) {
                attempts.computeIfPresent(key, (k, n) -> n <= 1 ? null : n - 1);
            }
            throw failure;
        }
    }

    private synchronized void reserve(String source, String key) {
        long now = clock.millis();
        if (now >= reset) {
            attempts.clear();
            reset = now + WINDOW;
        }
        if (attempts.getOrDefault(source, 0) >= 100 || attempts.getOrDefault(key, 0) >= 5
                || attempts.size() >= 4096) {
            throw new LockedException(LIMITED);
        }
        attempts.merge(source, 1, Integer::sum);
        attempts.merge(key, 1, Integer::sum);
    }

    @Override
    public boolean supports(Class<?> type) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
    }
}
