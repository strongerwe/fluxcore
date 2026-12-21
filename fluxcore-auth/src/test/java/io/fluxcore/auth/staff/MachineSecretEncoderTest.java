package io.fluxcore.auth.staff;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证机器密钥并发首次校验、到期与配置轮换。
 *
 * <p>类型：class；源文件：MachineSecretEncoderTest.java</p>
 * <p>创建时间：2026-12-18 15:15:05</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class MachineSecretEncoderTest {
    @Test
    void fastPathIsBoundToSecretHashAndAbsoluteDeadline() throws Exception {
        String secret = "ab".repeat(24);
        var delegate = mock(PasswordEncoder.class);
        var clock = new AtomicLong();
        var encoder = new MachineSecretEncoder("hash", delegate, clock::get);
        when(delegate.matches(secret, "hash")).thenReturn(true);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var jobs = java.util.stream.IntStream.range(0, 32)
                    .mapToObj(i -> pool.submit(() -> encoder.matches(secret, "hash"))).toList();
            for (var job : jobs) {
                assertTrue(job.get());
            }
        }
        clock.set(TimeUnit.SECONDS.toNanos(59));
        assertTrue(encoder.matches(secret, "hash"));
        verify(delegate).matches(secret, "hash");
        assertFalse(encoder.matches("ff".repeat(24), "hash"));
        assertFalse(encoder.matches(secret, "new-hash"));
        clock.set(TimeUnit.SECONDS.toNanos(60));
        assertTrue(encoder.matches(secret, "hash"));
        verify(delegate, times(2)).matches(secret, "hash");
        assertTrue(new MachineSecretEncoder("hash", delegate, clock::get).matches(secret, "hash"));
        verify(delegate, times(3)).matches(secret, "hash");
    }

    @Test
    void neverReusesFailuresOrHumanPasswords() {
        var delegate = mock(PasswordEncoder.class);
        var encoder = new MachineSecretEncoder("hash", delegate, System::nanoTime);
        when(delegate.matches("other", "hash")).thenReturn(true);
        for (int i = 0; i < 2; i++) {
            assertTrue(encoder.matches("other", "hash"));
            assertFalse(encoder.matches("fa".repeat(24), "hash"));
        }
        verify(delegate, times(2)).matches("other", "hash");
        verify(delegate, times(2)).matches("fa".repeat(24), "hash");
    }
}
