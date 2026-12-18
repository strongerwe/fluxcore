package io.fluxcore.user.staff;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 使用真实本机员工库验证内部服务认证和最小响应。
 *
 * <p>类型：class；源文件：LocalStaffTest.java</p>
 * <p>创建时间：2026-12-18 12:57:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
@ActiveProfiles("staff-local")
@AutoConfigureMockMvc(print = org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "FLUXCORE_USER_SETTINGS", matches = ".+")
class LocalStaffTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    @Transactional
    void verifyConstraintsAndRuntimeGrants(@Autowired JdbcTemplate db) {
        var id = db.queryForObject("SELECT id FROM staff_account WHERE login='local_admin' FOR UPDATE", Long.class);
        assertNotNull(id);
        assertThrows(DataAccessException.class, () -> db.queryForList("SELECT id FROM staff_audit LIMIT 1"));
        String insert = """
                INSERT INTO staff_account(login,display_name,password_hash,role_code,row_version,created_at,updated_at)
                VALUES (?, '测试', 'invalid', ?, ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """;
        assertEquals(1, db.update(insert, "boundary_sample", "READ_ONLY", 9007199254740991L));
        assertThrows(DataAccessException.class, () -> db.update(insert, "boundary_sample", "READ_ONLY", 0));
        assertThrows(DataAccessException.class, () -> db.update(insert, "bad_version", "ADMIN", 9007199254740992L));
        assertThrows(DataAccessException.class, () -> db.update(insert, "bad_role", "admin", 0));
        String audit = """
                INSERT INTO staff_audit(actor_id,target_id,action,before_state,after_state,trace_id,created_at)
                VALUES (?, ?, 'EDIT_PROFILE', ?, ?, 'constraint-test', UTC_TIMESTAMP(3))
                """;
        assertEquals(1, db.update(audit, id, id, "{\"rowVersion\":0}",
                "{\"rowVersion\":1,\"changedFields\":[\"displayName\"]}"));
        assertThrows(DataAccessException.class, () -> db.update(audit, null, id, "{}", "{}"));
        assertThrows(DataAccessException.class, () -> db.update(audit, id, -1L, "{}", "{}"));
        assertThrows(DataAccessException.class, () -> db.update(audit, id, id, null, "{}"));
        assertThrows(DataAccessException.class, () -> db.update(audit, id, id, "null", "{}"));
        assertThrows(DataAccessException.class, () -> db.update(audit, id, id, "{}", "[]"));
    }

    @Test
    void verifyInternalAccess() throws Exception {
        var dir = Path.of(System.getenv("FLUXCORE_USER_SETTINGS")).getParent();
        String key = Files.readString(dir.resolve("auth-to-user.password")).strip();
        String basic = "Basic " + Base64.getEncoder().encodeToString(("fluxcore-auth:" + key).getBytes());
        String check = "/internal/staff/session-check";
        String auth = "/internal/staff/authenticate";
        for (String credential : new String[]{"Bearer invalid", "Basic YTpi", ""}) {
            var rejected = mvc.perform(post(check).header("Authorization", credential)
                    .contentType("application/json").content("{}")).andReturn().getResponse();
            assertEquals(401, rejected.getStatus());
            assertNotNull(rejected.getHeader("WWW-Authenticate"));
        }
        var remote = mvc.perform(post(check).with(request -> {
            request.setRemoteAddr("192.0.2.1");
            return request;
        }).header("Authorization", basic).contentType("application/json").content("{}")).andReturn().getResponse();
        assertEquals(403, remote.getStatus());
        var login = Map.of("login", "local_admin", "password", Files.readString(dir.resolve("local-admin.password")).strip());
        var response = mvc.perform(post(auth).header("Authorization", basic)
                .contentType("application/json").content(json.writeValueAsBytes(login))).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        var identity = json.readTree(response.getContentAsByteArray());
        assertEquals(2, identity.size());
        assertTrue(identity.path("sub").asText().matches("staff:[1-9][0-9]*"));
        assertTrue(identity.path("sessionVersion").isIntegralNumber());
        var active = mvc.perform(post(check).header("Authorization", basic)
                .contentType("application/json").content(response.getContentAsByteArray())).andReturn().getResponse();
        assertEquals(200, active.getStatus());
        assertTrue(json.readTree(active.getContentAsByteArray()).path("active").asBoolean());
        var denied = mvc.perform(post(check).header("Authorization", basic).header("Origin","https://example.invalid")
                .contentType("application/json").content("{}")).andReturn().getResponse();
        assertEquals(403, denied.getStatus());
    }
}
