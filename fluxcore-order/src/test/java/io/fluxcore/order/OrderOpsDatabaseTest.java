package io.fluxcore.order;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.reliable.SaleEvidence;

/**
 * 在隔离 MySQL 只读账号下验证售后运维查询与权限边界。
 *
 * <p>类型：class；源文件：OrderOpsDatabaseTest.java</p>
 * <p>创建时间：2026-12-31 22:27:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@EnabledIfEnvironmentVariable(named="OPS_PORT",matches="[0-9]{1,5}")
class OrderOpsDatabaseTest {
    @Test
    void isolatedReadOnlyEvidence() {
        String url = "jdbc:mysql://127.0.0.1:"+System.getenv("OPS_PORT")+"/ops_order";
        var db = new JdbcTemplate(new DriverManagerDataSource(url,"ops_order",System.getenv("OPS_DB_PASSWORD")));
        String sale = "AS"+"C".repeat(32);
        String order = "FC"+"A".repeat(32);
        var evidence = SaleEvidence.messages(db,sale);
        assertFalse(evidence.toString().contains("wire="));
        var json = new ObjectMapper();
        assertEquals(0,json.valueToTree(evidence).at("/sent/0/conflict").asInt(-1));
        var auth = mock(Checkout.class);
        var actor = new Checkout.Actor(1,"ignored","trace",0);
        var profile = json.createObjectNode().put("id","1");
        profile.putArray("permissions").add("after-sales-ops:read");
        when(auth.get(actor,18082,"admin/me")).thenReturn(profile);
        var controller = new OperationsController(json,auth,null,db,null);
        for (String page : java.util.List.of("exceptions","checks","recoveries")) {
            var req = new MockHttpServletRequest("GET","/api/admin/operations/after-sales/"+page);
            when(auth.localActor(req,false,null)).thenReturn(actor);
            if (!page.equals("exceptions")) {
                req.setQueryString("orderNo="+order);
                req.addParameter("orderNo",order);
            }
            var response = controller.read(req);
            assertEquals(200,response.getStatusCode().value());
            var items = json.findAndRegisterModules().valueToTree(response.getBody()).at("/data/items");
            assertTrue(items.isArray());
            assertEquals(page.equals("exceptions") ? 1 : page.equals("checks") ? 20 : 0,items.size());
            if (page.equals("checks")) {
                var data = json.valueToTree(response.getBody()).path("data");
                String cursor = data.path("nextCursor").asText();
                req.addParameter("cursor",cursor);
                req.setQueryString("orderNo="+order+"&cursor="+cursor);
                var second = json.valueToTree(controller.read(req).getBody()).at("/data/items");
                assertEquals(1,second.size());
                assertNotEquals(items.at("/19/caseNo"),second.at("/0/caseNo"));
                req.setParameter("orderNo","FC"+"E".repeat(32));
                req.setQueryString("orderNo="+req.getParameter("orderNo")+"&cursor="+cursor);
                assertEquals(400,controller.read(req).getStatusCode().value());
            }
            if (page.equals("exceptions")) {
                assertEquals("OVERDUE",items.at("/0/reason").asText());
            }
        }
    }
}
