package io.fluxcore.auth.staff;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;

/**
 * 将员工主体和登录会话的生存期绑定并隔离不同设备。
 *
 * <p>类型：class；源文件：StaffSession.java</p>
 * <p>创建时间：2026-12-18 13:05:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class StaffSession implements Principal, HttpSessionBindingListener {
    private final String subject;
    private final String loginName;
    private final long version;
    private final Instant deadline;
    private Instant idleDeadline;
    private boolean revoked;
    private volatile HttpSession browserSession;

    StaffSession(String subject, String loginName, long version, Instant created) {
        this.loginName = loginName;
        this.subject = subject;
        this.version = version;
        this.deadline = created.plus(Duration.ofHours(8));
        this.idleDeadline = created.plus(Duration.ofMinutes(30));
    }

    @Override
    public String getName() {
        return subject;
    }

    String loginName() {
        return loginName;
    }

    long version() {
        return version;
    }

    synchronized boolean active(Instant now) {
        return !revoked && now.isBefore(deadline) && now.isBefore(idleDeadline);
    }

    synchronized void interact(Instant now) {
        if (active(now)) {
            idleDeadline = now.plus(Duration.ofMinutes(30));
        }
    }

    synchronized void revoke() {
        revoked = true;
    }

    @Override
    public void valueBound(HttpSessionBindingEvent event) {
        browserSession = event.getSession();
    }

    void invalidateBrowserSession() {
        HttpSession session = browserSession;
        if (session != null) {
            try {
                if (session.getAttribute("staffLogin") == this) {
                    session.invalidate();
                }
            } catch (IllegalStateException alreadyInvalidated) {
                // 退出和会话超时可能同时发生。
            }
        }
    }

    @Override
    public void valueUnbound(HttpSessionBindingEvent event) {
        browserSession = null;
        revoke();
    }
}
