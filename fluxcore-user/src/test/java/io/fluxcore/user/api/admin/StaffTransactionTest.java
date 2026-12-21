package io.fluxcore.user.api.admin;

import io.fluxcore.user.staff.StaffAuthentication;
import io.fluxcore.user.staff.StaffCredentialMapper;
import io.fluxcore.user.staff.StaffMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static io.fluxcore.user.api.admin.StaffService.Field.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * 使用本机隔离库复验审计回滚和密码验证期间的会话版本竞争。
 *
 * <p>类型：class；源文件：StaffTransactionTest.java</p>
 * <p>创建时间：2026-12-18 14:36:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
@ActiveProfiles("staff-local")
@EnabledIfEnvironmentVariable(named = "FLUXCORE_USER_SETTINGS", matches = ".+")
@EnabledIfEnvironmentVariable(named = "FLUXCORE_STAFF_WRITE_TEST", matches = "true")
class StaffTransactionTest {
    @Autowired StaffMapper staff;
    @Autowired StaffCredentialMapper credentials;
    @Autowired StaffService service;
    @Autowired StaffAuthentication authentication;

    @Test
    void rollbackAndCheckFreshSessionAfterPasswordRead() {
        long adminId = staff.idOf("local_admin");
        var account = staff.selectById(adminId);
        assertNull(account.getPasswordHash());
        assertNull(credentials.selectById(adminId).getPasswordHash());
        assertEquals(1L, staff.count("local_admin"));
        assertTrue(staff.count(null) >= 1);
        assertEquals(0L, staff.count("missing_" + UUID.randomUUID()));
        assertEquals(staff.find(adminId), staff.page("local_admin", 1, 0).getFirst());
        long version = account.getSessionVersion();
        assertEquals("local_admin", credentials.currentStaff(adminId, version).get("login"));
        assertNull(credentials.currentStaff(adminId, version + 1));
        var admin = new StaffService.Actor(adminId, staff.lockOperator(adminId).sessionVersion());
        String login = "m6_" + UUID.randomUUID();
        String password = UUID.randomUUID().toString();
        var created = service.create(admin, login, "竞争验证", password, "READ_ONLY", "m6-create");
        long id = Long.parseLong(created.id());
        try {
            // 非法追踪号触发真实审计 CHECK 约束，在事务外重新读取人员。
            assertThrows(DataAccessException.class,
                    () -> service.change(admin, id, 0, PROFILE, "必须回滚", "invalid trace"));
            assertEquals(created, staff.find(id));

            // 只控制两次真实查询之间的时序，另一个线程独立提交两次状态变更。
            var delayed = mock(StaffCredentialMapper.class, delegatesTo(credentials));
            doAnswer(call -> {
                var initial = credentials.credentials(login);
                CompletableFuture.runAsync(() -> {
                    service.change(admin, id, 0, STATUS, "false", "m6-disable");
                    service.change(admin, id, 1, STATUS, "true", "m6-enable");
                }).get(10, TimeUnit.SECONDS);
                return initial;
            }).when(delayed).credentials(login);
            assertNull(new StaffAuthentication(delayed).authenticate(login, password));
            verify(delayed).active(id, 0);
            assertEquals(1L, authentication.authenticate(login, password).get("sessionVersion"));

            var stale = new StaffService.Actor(id, 0);
            var current = new StaffService.Actor(id, 1);
            assertEquals(401, assertThrows(StaffProblem.class,
                    () -> service.change(stale, id, 2, PROFILE, "过期会话", "m6-denied")).status);
            assertEquals(403, assertThrows(StaffProblem.class,
                    () -> service.change(current, id, 2, ROLE, "ADMIN", "m6-denied")).status);
            assertEquals(2, staff.find(id).rowVersion());
        } finally {
            var last = staff.find(id);
            if (last.enabled()) {
                service.change(admin, id, last.rowVersion(), STATUS, "false", "m6-retire");
            }
        }
    }
}
