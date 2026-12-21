package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.ApiError;
import io.fluxcore.user.staff.StaffCredentialMapper;
import io.fluxcore.user.staff.StaffMapper;
import io.fluxcore.user.staff.StaffMapper.Person;
import io.fluxcore.user.staff.StaffPasswords;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * 在一致的人员快照中分页，按固定锁序复核操作者并原子写入审计。
 *
 * <p>类型：class；源文件：StaffService.java</p>
 * <p>创建时间：2026-12-18 14:33:55</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Service
@Profile("staff-local")
class StaffService {
    static final long MAX_VERSION = 9007199254740991L;
    record Actor(long id, long sessionVersion) {}
    record Page(int page, int size, long total, List<Person> items) {}
    enum Field {
        PROFILE("staff:edit"), ROLE("staff:role"), STATUS("staff:status");
        final String permission;
        Field(String permission) { this.permission = permission; }
    }

    private final StaffMapper staff;
    private final StaffCredentialMapper credentials;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;

    StaffService(StaffMapper staff, StaffCredentialMapper credentials, TransactionTemplate transactions, ObjectMapper json) {
        this.staff = staff;
        this.credentials = credentials;
        this.transactions = transactions;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(Actor actor, String login, int page, int size) {
        var current = StaffTiming.query("db.reader",
                () -> credentials.currentStaff(actor.id(), actor.sessionVersion()));
        if (current == null) {
            throw new StaffProblem(401, ApiError.UNAUTHENTICATED);
        }
        require(current.get("roleCode"), "staff:read");
        long total = StaffTiming.query("db.count", () -> staff.count(login));
        long offset = (page - 1L) * size;
        return new Page(page, size, total, offset >= total ? List.of()
                : StaffTiming.query("db.page", () -> staff.page(login, size, offset)));
    }

    Person create(Actor actor, String login, String name, String password, String role, String trace) {
        String hash;
        try {
            hash = StaffPasswords.hash(password);
        } catch (IllegalArgumentException invalid) {
            throw StaffProblem.invalid();
        }
        return transactions.execute(tx -> {
            lockActor(actor, "staff:create");
            try {
                checkOne(staff.insertStaff(login, name, hash, role));
            } catch (DuplicateKeyException duplicate) {
                if (!duplicate.getMostSpecificCause().getMessage().contains("uk_staff_login")) {
                    throw duplicate;
                }
                throw new StaffProblem(409, "LOGIN_EXISTS", "登录名已存在");
            }
            long id = staff.idOf(login);
            audit(actor, id, "CREATE", null, Map.of("role", role, "enabled", true, "rowVersion", 0), trace);
            return staff.find(id);
        });
    }

    Person change(Actor actor, long id, long version, Field field, String value, String trace) {
        return transactions.execute(tx -> {
            // 对每个不同的主键只加锁一次，始终先锁数值较小的一行。
            Person target = id < actor.id() ? staff.lockTarget(id) : null;
            lockActor(actor, field.permission);
            if (id >= actor.id()) {
                target = id == actor.id() ? staff.find(id) : staff.lockTarget(id);
            }
            if (target == null) {
                throw new StaffProblem(404, "STAFF_NOT_FOUND", "人员不存在");
            }
            String name = field == Field.PROFILE ? value : target.displayName();
            String role = field == Field.ROLE ? value : target.role();
            boolean enabled = field == Field.STATUS ? Boolean.parseBoolean(value) : target.enabled();
            if (id == actor.id() && (!enabled || !"ADMIN".equals(role))) {
                throw new StaffProblem(409, "SELF_LOCKOUT", "不能停用本人或撤销本人的管理员权限");
            }
            if (version != target.rowVersion()) {
                throw new StaffProblem(409, "STALE_VERSION", "人员信息已更新，请刷新后重试");
            }
            if (name.equals(target.displayName()) && role.equals(target.role()) && enabled == target.enabled()) {
                return target;
            }
            if (version >= MAX_VERSION) {
                throw new IllegalStateException("人员版本达到上限");
            }
            checkOne(staff.updateStaff(id, version, name, role, enabled, target.enabled() && !enabled ? 1 : 0));
            switch (field) {
                case PROFILE -> audit(actor, id, "EDIT_PROFILE", Map.of("rowVersion", version),
                        Map.of("rowVersion", version + 1, "changedFields", List.of("displayName")), trace);
                case ROLE -> audit(actor, id, "CHANGE_ROLE", Map.of("role", target.role(), "rowVersion", version),
                        Map.of("role", role, "rowVersion", version + 1), trace);
                case STATUS -> audit(actor, id, enabled ? "ENABLE" : "DISABLE",
                        Map.of("enabled", target.enabled(), "rowVersion", version),
                        Map.of("enabled", enabled, "rowVersion", version + 1), trace);
            }
            return staff.find(id);
        });
    }

    private void lockActor(Actor actor, String permission) {
        var current = staff.lockOperator(actor.id());
        if (current == null || !current.enabled() || current.sessionVersion() != actor.sessionVersion()) {
            throw new StaffProblem(401, ApiError.UNAUTHENTICATED);
        }
        require(current.role(), permission);
    }

    private void require(String role, String permission) {
        if (!AdminIdentity.permissionsFor(role).contains(permission)) {
            throw new StaffProblem(403, ApiError.ACCESS_DENIED);
        }
    }

    private void audit(Actor actor, long id, String action, Map<String, Object> before,
                       Map<String, Object> after, String trace) {
        try {
            checkOne(staff.audit(actor.id(), id, action, before == null ? null : json.writeValueAsString(before),
                    json.writeValueAsString(after), trace));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("审计序列化失败", error);
        }
    }

    private void checkOne(int count) {
        if (count != 1) {
            throw new IllegalStateException("人员或审计写入行数异常");
        }
    }
}
