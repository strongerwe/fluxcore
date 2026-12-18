package io.fluxcore.auth.staff;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证登录会话空闲超时绝对期限及撤销边界。
 *
 * <p>类型：class；源文件：StaffSessionTest.java</p>
 * <p>创建时间：2026-12-18 13:10:03</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class StaffSessionTest {
    @Test
    void checksDoNotExtendIdleLifeOrReviveExpiredSession() {
        var now = Instant.EPOCH;
        var login = new StaffSession("staff:1", "test_user", 0, now);
        assertTrue(login.active(now.plusSeconds(1799)));
        login.interact(now.plusSeconds(1800));
        assertFalse(login.active(now.plusSeconds(1800)));
    }

    @Test
    void interactiveLoginHasHardLimitAndSeparateLifetime() {
        var now = Instant.EPOCH;
        var first = new StaffSession("staff:1", "test_user", 0, now);
        var other = new StaffSession("staff:1", "test_user", 0, now);
        first.revoke();
        assertFalse(first.active(now));
        for (int minute = 20; minute < 480; minute += 20) {
            other.interact(now.plusSeconds(minute * 60));
        }
        assertTrue(other.active(now.plusSeconds(28799)));
        assertFalse(other.active(now.plusSeconds(28800)));
    }
}
