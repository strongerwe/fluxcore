package io.fluxcore.auth.staff;

import org.springframework.security.crypto.password.PasswordEncoder;

import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import org.springframework.security.authentication.AuthenticationServiceException;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * 仅为指定内省服务短期保存经完整校验的机器密钥指纹。
 *
 * <p>类型：class；源文件：MachineSecretEncoder.java</p>
 * <p>创建时间：2026-12-18 15:15:19</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class MachineSecretEncoder implements PasswordEncoder {
    private static final Pattern MACHINE_SECRET = Pattern.compile("[a-f0-9]{48}");
    private static final long TTL = TimeUnit.SECONDS.toNanos(60);
    private static final String MAC = "HmacSHA256";
    private final String configuredHash;
    private final PasswordEncoder delegate;
    private final LongSupplier clock;
    private final SecretKey key;
    private static final long EARLY = TimeUnit.SECONDS.toNanos(45);
    private static final long WAIT = TimeUnit.MILLISECONDS.toNanos(500);
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MachineSecretEncoder.class);
    private final boolean earlyReview;
    private final String domain;
    private volatile Entry verified;
    private Review pending;

    private static final class Review {
        final CountDownLatch done = new CountDownLatch(1);
        final byte[] fingerprint;
        int waiters;
        boolean success;
        boolean failed;

        Review(byte[] fingerprint) {
            this.fingerprint = fingerprint;
        }
    }

    private record Entry(byte[] fingerprint, long started) {}

    MachineSecretEncoder(String configuredHash, PasswordEncoder delegate, LongSupplier clock) {
        this(configuredHash, delegate, clock, false, "default");
    }

    MachineSecretEncoder(String configuredHash, PasswordEncoder delegate, LongSupplier clock,
                         boolean earlyReview, String domain) {
        this.earlyReview = earlyReview;
        this.domain = domain;
        this.configuredHash = configuredHash;
        this.delegate = delegate;
        this.clock = clock;
        try {
            key = KeyGenerator.getInstance(MAC).generateKey();
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("无法初始化服务密钥校验", failure);
        }
    }

    @Override
    public boolean matches(CharSequence raw, String encoded) {
        if (!configuredHash.equals(encoded) || raw == null || !MACHINE_SECRET.matcher(raw).matches()) {
            return delegate.matches(raw, encoded);
        }
        byte[] fingerprint = fingerprint(raw);
        if (earlyReview) {
            return review(raw, fingerprint);
        }
        if (hit(fingerprint)) {
            return true;
        }
        synchronized (this) {
            if (hit(fingerprint)) {
                return true;
            }
            if (!delegate.matches(raw, encoded)) {
                return false;
            }
            verified = new Entry(fingerprint, clock.getAsLong());
            return true;
        }
    }

    // 配置与域在实例生命周期内不可变。锁只保护选举与发布，完整校验和等待都在锁外。
    private boolean review(CharSequence raw, byte[] candidate) {
        long start = System.nanoTime();
        Review current;
        boolean leader;
        String kind;
        synchronized (this) {
            Entry entry = verified;
            if (entry != null && !MessageDigest.isEqual(entry.fingerprint(), candidate)) {
                return false;
            }
            long age = entry == null ? TTL : clock.getAsLong() - entry.started();
            if (age < EARLY || (age < TTL && pending != null)) {
                return true;
            }
            kind = entry == null ? "cold" : age < TTL ? "early" : "expired";
            leader = pending == null;
            if (leader) {
                pending = new Review(candidate);
            } else if (!MessageDigest.isEqual(pending.fingerprint, candidate)) {
                return false;
            } else {
                pending.waiters++;
            }
            current = pending;
        }
        if (!leader) {
            return await(current, candidate, start);
        }

        boolean success = false;
        boolean failed = true;
        try {
            success = delegate.matches(raw, configuredHash);
            failed = false;
            return success;
        } catch (RuntimeException failure) {
            throw new AuthenticationServiceException("服务凭据复核不可用", failure);
        } finally {
            synchronized (this) {
                verified = success ? new Entry(candidate, clock.getAsLong()) : null;
                current.success = success;
                current.failed = failed;
                pending = null;
                current.done.countDown();
            }
            LOG.info("machine domain={} review={} elapsedUs={} result={} waiters={}", domain, kind,
                    TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - start),
                    failed ? "error" : success ? "ok" : "rejected", current.waiters);
        }
    }

    private boolean await(Review current, byte[] candidate, long start) {
        try {
            if (!current.done.await(WAIT - (System.nanoTime() - start), TimeUnit.NANOSECONDS)
                    || current.failed || System.nanoTime() - start >= WAIT) {
                throw new AuthenticationServiceException("服务凭据复核不可用");
            }
            return current.success && hit(candidate);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AuthenticationServiceException("服务凭据复核中断", interrupted);
        }
    }

    private boolean hit(byte[] candidate) {
        var entry = verified;
        return entry != null && clock.getAsLong() - entry.started() < TTL
                && MessageDigest.isEqual(entry.fingerprint(), candidate);
    }

    private byte[] fingerprint(CharSequence raw) {
        try {
            Mac mac = Mac.getInstance(MAC);
            mac.init(key);
            return mac.doFinal(raw.toString().getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("无法复核服务密钥", failure);
        }
    }

    @Override
    public String encode(CharSequence raw) {
        return delegate.encode(raw);
    }

    @Override
    public boolean upgradeEncoding(String encoded) {
        return delegate.upgradeEncoding(encoded);
    }
}
