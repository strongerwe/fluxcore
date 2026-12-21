package io.fluxcore.user.customer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用回滚事务验证消费者目录索引、同名隔离和口令策略。
 *
 * <p>类型：class；源文件：CustomerDirectoryTest.java</p>
 * <p>创建时间：2026-12-18 15:36:25</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
@ActiveProfiles({"staff-local", "mall-local"})
@EnabledIfEnvironmentVariable(named = "FLUXCORE_MALL_TEST", matches = "true")
@Transactional
class CustomerDirectoryTest {
    @Autowired CustomerDirectory directory;
    @Autowired CustomerMapper accounts;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    @Test
    void uniqueLoginAndFreshIdentity() {
        String name = "buyer_" + UUID.randomUUID();
        var data = json.createObjectNode().put("login", " " + name.toUpperCase(java.util.Locale.ROOT) + " ")
                .put("displayName", " 小禾 ").put("password", "short");
        assertEquals(400, directory.register(data).getStatusCode().value());
        data.put("password", UUID.randomUUID().toString()).put("role", "ADMIN");
        assertEquals(400, directory.register(data).getStatusCode().value());
        data.remove("role");
        assertEquals(200, directory.register(data).getStatusCode().value());
        data.put("login", name);
        assertEquals(409, directory.register(data).getStatusCode().value());
        data.remove("displayName");
        var result = directory.authenticate(data);
        assertEquals(200, result.getStatusCode().value());
        var check = json.valueToTree(result.getBody());
        assertTrue(check.path("sub").asText().startsWith("customer:"));
        assertFalse(check.has("password"));
        long id = Long.parseLong(check.path("sub").asText().substring("customer:".length()));
        assertNull(accounts.selectById(id).getPasswordHash());
        assertEquals(java.util.Map.of("login", name, "displayName", "小禾"), accounts.current(id, 0));
        assertTrue(json.valueToTree(directory.check(check).getBody()).path("active").asBoolean());
        var stale = json.createObjectNode().put("sub", check.path("sub").asText()).put("sessionVersion", 1);
        assertFalse(json.valueToTree(directory.check(stale).getBody()).path("active").asBoolean());
        data.put("password", UUID.randomUUID().toString());
        assertEquals(401, directory.authenticate(data).getStatusCode().value());
    }

    @Test
    void uniqueAndPrimaryIndexes() {
        String prefix = "idx_" + UUID.randomUUID();
        db.update("""
                INSERT INTO customer_account(login,display_name,password_hash,created_at,updated_at)
                WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<1000)
                SELECT CONCAT(?,n),'索引验证','disabled',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM seq
                """, prefix);
        String login = prefix + "500";
        long id = db.queryForObject("SELECT id FROM customer_account WHERE login=?", Long.class, login);
        assertEquals("uk_customer_login", db.queryForMap(
                "EXPLAIN SELECT id FROM customer_account WHERE login=?", login).get("key"));
        assertEquals("PRIMARY", db.queryForMap(
                "EXPLAIN SELECT login FROM customer_account WHERE id=? AND enabled=1 AND session_version=0", id).get("key"));
    }
}
