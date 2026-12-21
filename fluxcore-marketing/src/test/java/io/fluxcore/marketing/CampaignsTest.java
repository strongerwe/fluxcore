package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.security.MarketingRoute;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static io.fluxcore.marketing.Campaigns.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证活动规则、并发编辑、回执重放和授权回滚。
 *
 * <p>类型：class；源文件：CampaignsTest.java</p>
 * <p>创建时间：2026-12-21 12:01:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
class CampaignsTest {
    final ObjectMapper json = new ObjectMapper();

    ObjectNode draft(int quota) {
        var b = json.createObjectNode().put("requestId",uuid()).put("kind","COUPON").put("title","满两百减三十")
                .put("quota",quota).put("startAt",Instant.now().plusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())
                .put("endAt",Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
        b.putObject("rule").put("thresholdCent",20000).put("reductionCent",3000)
                .put("useUntil",Instant.now().plusSeconds(14400).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
        return b;
    }

    @Test
    void rulesAndPaths() {
        var b = draft(10);
        assertEquals(3000,Draft.parse(b).reduction());
        ((ObjectNode)b.get("rule")).put("reductionCent",20001);
        assertThrows(Problem.class,() -> Draft.parse(b));
        assertThrows(Problem.class,() -> Draft.parse(draft(0)));
        assertThrows(Problem.class,() -> Draft.parse(draft(10).put("kind","FLASH")));
        var path = "/api/mall/marketing/campaigns/"+uuid();
        assertTrue(MarketingRoute.match(path).anonymous());
        assertFalse(MarketingRoute.match(path+"/claim").anonymous());
        assertNull(MarketingRoute.match(path+"/claim/"));
        assertNull(MarketingRoute.match(path.replace("mall","admin")+"/claim"));
    }

    static Properties settings() throws Exception {
        var p = new Properties();
        try (var in = Files.newInputStream(Path.of(System.getenv("FLUXCORE_MARKETING_SETTINGS")))) {
            p.load(in);
        }
        assertTrue(p.getProperty("spring.datasource.url").matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/day3_marketing_test[?].*"));
        return p;
    }

    Campaigns service() throws Exception {
        var p = settings();
        var ds = new DriverManagerDataSource(p.getProperty("spring.datasource.url"),
                p.getProperty("spring.datasource.username"),p.getProperty("spring.datasource.password"));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        return new Campaigns(new JdbcTemplate(ds),tx,json);
    }

    @Test
    @EnabledIfEnvironmentVariable(named="FLUXCORE_MARKETING_TEST",matches="isolated")
    void concurrentEditAndReplay() throws Exception {
        try (var c = service(); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var b = draft(100);
            Runnable ok = () -> {};
            var first = c.save(1,"CREATE",null,b,uuid(),ok);
            assertEquals(201,first.status());
            String key = ((Receipt)first.data()).campaignId();
            assertEquals(first.data(),c.save(1,"CREATE",null,b,uuid(),ok).data());
            assertNull(c.receipt(2,b.path("requestId").asText(),null));
            assertThrows(Problem.class,() -> c.get(key,true,false));
            assertEquals(409,assertThrows(Problem.class,() -> c.save(1,"CREATE",null,b.put("quota",1),uuid(),ok)).status);
            Callable<Integer> edit = () -> {
                try {
                    return c.save(1,"EDIT",key,draft(99).put("version","1"),uuid(),ok).status();
                } catch (Problem e) {
                    return e.status;
                }
            };
            var a = pool.submit(edit);
            var other = pool.submit(edit);
            assertEquals(Set.of(200,409),Set.of(a.get(),other.get()));
            var action = json.createObjectNode().put("version","2").put("requestId",uuid());
            assertThrows(SecurityException.class,() -> c.save(1,"PUBLISH",key,action,uuid(),() -> {
                throw new SecurityException();
            }));
            assertEquals("DRAFT",c.get(key,false,false).get("status"));
            c.save(1,"PUBLISH",key,action,uuid(),ok);
            assertEquals("PREPARING",c.get(key,true,false).get("status"));
            c.save(1,"STOP",key,action.put("version","3").put("requestId",uuid()),uuid(),ok);
            assertEquals("STOPPED",c.get(key,true,false).get("status"));
        }
    }
}
