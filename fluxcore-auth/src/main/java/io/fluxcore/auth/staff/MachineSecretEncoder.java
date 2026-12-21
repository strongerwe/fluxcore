package io.fluxcore.auth.staff;

import org.springframework.security.crypto.password.PasswordEncoder;

import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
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
    private volatile Entry verified;

    private record Entry(byte[] fingerprint, long started) {}

    MachineSecretEncoder(String configuredHash, PasswordEncoder delegate, LongSupplier clock) {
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
