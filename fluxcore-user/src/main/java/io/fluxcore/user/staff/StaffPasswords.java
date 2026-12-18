package io.fluxcore.user.staff;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 封装员工口令的自适应哈希及验证。
 *
 * <p>类型：class；源文件：StaffPasswords.java</p>
 * <p>创建时间：2026-12-18 12:55:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public final class StaffPasswords {
    private static final PasswordEncoder ENCODER = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);

    private StaffPasswords() {}

    public static String hash(String password) {
        if (!validLength(password) || password.isBlank() || weak(password)) {
            throw new IllegalArgumentException("初始口令不符合要求");
        }
        String encoded = ENCODER.encode(password);
        if (encoded.length() > 255) {
            throw new IllegalStateException("哈希超出字段长度");
        }
        return encoded;
    }

    private static boolean weak(String password) {
        String normalized = password.strip().toLowerCase(java.util.Locale.ROOT);
        return normalized.matches("(?s)(.{1,10})\\1+")
                || normalized.matches("(password|qwerty|admin|letmein|welcome|fluxcore|123456)[0-9!@#$%^&*._-]*")
                || "012345678901234567890123456789".contains(normalized)
                || "abcdefghijklmnopqrstuvwxyz".contains(normalized);
    }

    static boolean validLength(String password) {
        if (password == null || password.length() > 256) {
            return false;
        }
        int length = password.codePointCount(0, password.length());
        return length >= 15 && length <= 128;
    }

    public static boolean matches(String password, String hash) {
        return validLength(password) && ENCODER.matches(password, hash);
    }
}
