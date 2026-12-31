package io.fluxcore.inventory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.env.MockEnvironment;

/**
 * 在隔离 MySQL 只读账号下验证售后运维查询与权限边界。
 *
 * <p>类型：class；源文件：InventoryOpsDatabaseTest.java</p>
 * <p>创建时间：2026-12-31 22:27:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@EnabledIfEnvironmentVariable(named="OPS_PORT",matches="[0-9]{1,5}")
class InventoryOpsDatabaseTest {
    @Test
    void isolatedReadOnlyEvidence() {
        String url = "jdbc:mysql://127.0.0.1:"+System.getenv("OPS_PORT")+"/ops_inventory";
        var db = new JdbcTemplate(new DriverManagerDataSource(url,"ops_inventory",System.getenv("OPS_DB_PASSWORD")));
        String sale = "AS"+"C".repeat(32);
        String order = "FC"+"A".repeat(32);
        String key = "a".repeat(64);
        var service = new RestockEvidence(db,new MockEnvironment()
                .withProperty("fluxcore.after-sales.ops.inventory-key",key));
        var req = new MockHttpServletRequest("GET","/internal/after-sales/"+sale+"/evidence");
        assertEquals(403,service.evidence(req,sale).getStatusCode().value());
        req.addHeader("X-Order-No",order);
        req.addHeader("Authorization","Bearer "+key);
        var response = service.evidence(req,sale);
        assertEquals(200,response.getStatusCode().value());
        assertEquals("ABSENT",((java.util.Map<?,?>)response.getBody()).get("status"));
        req.addHeader("Authorization","Bearer staff");
        assertEquals(403,service.evidence(req,sale).getStatusCode().value());
    }
}
