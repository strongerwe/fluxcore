package io.fluxcore.user.staff;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证员工口令和会话版本的二次核对。
 *
 * <p>类型：class；源文件：StaffAuthenticationTest.java</p>
 * <p>创建时间：2026-12-18 12:57:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class StaffAuthenticationTest {
    private final StaffCredentialMapper mapper = mock(StaffCredentialMapper.class);
    private final StaffAuthentication staff = new StaffAuthentication(mapper);

    @Test
    void rejectsVersionChangedDuringPasswordCheck() {
        String password = UUID.randomUUID().toString();
        String hash = StaffPasswords.hash(password);
        assertNotEquals(hash, StaffPasswords.hash(password));
        when(mapper.credentials("alice")).thenReturn(Map.of("id", 3L, "passwordHash", hash,
                "enabled", true, "sessionVersion", 8L));
        when(mapper.active(3, 8)).thenReturn(false, true);
        assertNull(staff.authenticate(" ALICE ", password));
        assertEquals(Map.of("sub", "staff:3", "sessionVersion", 8L), staff.authenticate("alice", password));
        assertNull(staff.authenticate("alice", password + " "));
        verify(mapper, times(2)).active(3, 8);
    }

    @Test
    void refusesForeignOrInvalidSubjects() {
        for (String sub : new String[]{"customer:3", "staff:0", "staff:03", "staff:9223372036854775808"}) {
            assertFalse(staff.active(sub, 0));
        }
        verifyNoInteractions(mapper);
    }
}
