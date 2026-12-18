package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.util.LinkedMultiValueMap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证人员字段边界与身份来源，拒绝类型转换和越权字段。
 *
 * <p>类型：class；源文件：StaffControllerTest.java</p>
 * <p>创建时间：2026-12-18 14:37:23</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class StaffControllerTest {
    private final ObjectMapper json = new ObjectMapper();
    private final StaffService service = mock(StaffService.class);
    private final StaffController controller = new StaffController(service);
    private final UsernamePasswordAuthenticationToken auth = UsernamePasswordAuthenticationToken.authenticated(
            new AdminIdentity("42", "admin", "管理员", "ADMIN", AdminIdentity.permissionsFor("ADMIN")), null, List.of());

    @Test
    void defaultsAndNormalizesWithoutChangingPassword() {
        auth.setDetails(7L);
        var body = json.createObjectNode().put("login", " Alice_01 ").put("displayName", " 员工 ")
                .put("initialPassword", "  unchanged value  ");
        assertEquals(201, controller.create(auth, body, "create").getStatusCode().value());
        verify(service).create(new StaffService.Actor(42, 7), "alice_01", "员工", "  unchanged value  ", "READ_ONLY", "create");
    }

    @Test
    void rejectsInvalidChangesBeforeWriting() {
        var profile = json.createObjectNode().put("displayName", "姓名").put("rowVersion", 0);
        for (var invalid : List.of(profile.deepCopy().put("role", "ADMIN"), profile.deepCopy().put("rowVersion", "0"),
                profile.deepCopy().put("rowVersion", 0.5), profile.deepCopy().put("rowVersion", -1),
                profile.deepCopy().put("rowVersion", StaffService.MAX_VERSION + 1),
                profile.deepCopy().put("displayName", "员".repeat(65)), profile.deepCopy().putNull("displayName"))) {
            assertEquals(400, assertThrows(StaffProblem.class,
                    () -> controller.change(auth, "1", "profile", invalid, "bad")).status);
        }
        assertThrows(StaffProblem.class, () -> controller.change(auth, "01", "profile", profile, "bad"));
        var status = json.createObjectNode().put("enabled", "false").put("rowVersion", 1);
        assertThrows(StaffProblem.class, () -> controller.change(auth, "1", "status", status, "bad"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsDuplicateFiltersAndOversizedPages() {
        var params = new LinkedMultiValueMap<String, String>();
        params.add("size", "51");
        assertThrows(StaffProblem.class, () -> controller.list(auth, params, "bad"));
        params.set("size", "20");
        params.add("size", "10");
        assertThrows(StaffProblem.class, () -> controller.list(auth, params, "bad"));
        verifyNoInteractions(service);
    }
}
