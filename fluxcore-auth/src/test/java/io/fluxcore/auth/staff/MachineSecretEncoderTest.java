package io.fluxcore.auth.staff;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.concurrent.CountDownLatch;
import org.springframework.security.authentication.AuthenticationServiceException;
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

    @Test
    void earlyLeaderDoesNotBlockValidHitsButCannotExtendTheDeadline() throws Exception {
        var secret = "ab".repeat(24);
        var clock = new AtomicLong();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var delegate = mock(PasswordEncoder.class);
        when(delegate.matches(secret, "hash")).thenReturn(true).thenAnswer(call -> {
            entered.countDown();
            return release.await(5, TimeUnit.SECONDS);
        });
        var encoder = new MachineSecretEncoder("hash", delegate, clock::get, true, "mall");
        assertTrue(encoder.matches(secret, "hash"));
        clock.set(TimeUnit.MILLISECONDS.toNanos(44_999));
        assertTrue(encoder.matches(secret, "hash"));
        verify(delegate).matches(secret, "hash");
        clock.set(TimeUnit.SECONDS.toNanos(45));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var leader = pool.submit(() -> encoder.matches(secret, "hash"));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                for (long millis : new long[]{45_000, 59_999}) {
                    clock.set(TimeUnit.MILLISECONDS.toNanos(millis));
                    var hits = java.util.stream.IntStream.range(0, 32)
                            .mapToObj(i -> pool.submit(() -> encoder.matches(secret, "hash"))).toList();
                    for (var hit : hits) {
                        assertTrue(hit.get(1, TimeUnit.SECONDS));
                    }
                }
                assertFalse(encoder.matches("ff".repeat(24), "hash"));
                var rotated = new MachineSecretEncoder("new", delegate, clock::get, true, "staff");
                assertFalse(rotated.matches(secret, "new"));
                clock.set(TimeUnit.SECONDS.toNanos(60));
                assertThrows(AuthenticationServiceException.class, () -> encoder.matches(secret, "hash"));
                var interrupted = pool.submit(() -> {
                    Thread.currentThread().interrupt();
                    assertThrows(AuthenticationServiceException.class, () -> encoder.matches(secret, "hash"));
                    return Thread.currentThread().isInterrupted();
                });
                assertTrue(interrupted.get());
                var waiter = pool.submit(() -> encoder.matches(secret, "hash"));
                release.countDown();
                assertTrue(waiter.get());
                assertTrue(leader.get());
                assertFalse(rotated.matches(secret, "new"));
                clock.set(TimeUnit.SECONDS.toNanos(104));
                assertTrue(encoder.matches(secret, "hash"));
                verify(delegate, times(2)).matches(secret, "hash");
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void failuresClearTrustAndIdleTrafficRevalidates() {
        var secret = "ab".repeat(24);
        var clock = new AtomicLong();
        var delegate = mock(PasswordEncoder.class);
        when(delegate.matches(secret, "hash")).thenReturn(true, false, true)
                .thenThrow(new IllegalStateException()).thenReturn(true, false);
        var encoder = new MachineSecretEncoder("hash", delegate, clock::get, true, "mall");
        assertTrue(encoder.matches(secret, "hash"));
        clock.addAndGet(TimeUnit.SECONDS.toNanos(45));
        assertFalse(encoder.matches(secret, "hash"));
        assertTrue(encoder.matches(secret, "hash"));
        clock.addAndGet(TimeUnit.SECONDS.toNanos(45));
        assertThrows(AuthenticationServiceException.class, () -> encoder.matches(secret, "hash"));
        assertTrue(encoder.matches(secret, "hash"));
        clock.addAndGet(TimeUnit.SECONDS.toNanos(61));
        assertFalse(encoder.matches(secret, "hash"));
        verify(delegate, times(6)).matches(secret, "hash");
    }
}
