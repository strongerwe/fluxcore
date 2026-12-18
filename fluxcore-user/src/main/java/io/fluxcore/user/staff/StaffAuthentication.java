package io.fluxcore.user.staff;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 在密码比对后用新的主库读取复核员工登录资格。
 *
 * <p>类型：class；源文件：StaffAuthentication.java</p>
 * <p>创建时间：2026-12-18 12:56:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Service
@Profile("staff-local")
public class StaffAuthentication {
    private final StaffCredentialMapper mapper;
    private final String dummy = StaffPasswords.hash(UUID.randomUUID().toString());

    public StaffAuthentication(StaffCredentialMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> authenticate(String login, String password) {
        String normalized = login == null ? "" : login.strip();
        if (!normalized.matches("[A-Za-z0-9_-]{3,64}") || !StaffPasswords.validLength(password)) {
            return null;
        }
        var row = mapper.credentials(normalized.toLowerCase(Locale.ROOT));
        String hash = row == null ? dummy : (String) row.get("passwordHash");
        if (!StaffPasswords.matches(password, hash) || row == null
                || !Boolean.TRUE.equals(row.get("enabled"))) {
            return null;
        }
        long id = ((Number) row.get("id")).longValue();
        long version = ((Number) row.get("sessionVersion")).longValue();
        return mapper.active(id, version) ? Map.of("sub", "staff:" + id, "sessionVersion", version) : null;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean active(String sub, long version) {
        if (sub == null || !sub.matches("staff:[1-9][0-9]{0,18}") || version < 0) {
            return false;
        }
        try {
            return mapper.active(Long.parseLong(sub.substring(6)), version);
        } catch (NumberFormatException invalidId) {
            return false;
        }
    }
}
