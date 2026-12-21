package io.fluxcore.user.customer;

import io.fluxcore.common.TraceId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 在隔离数据库检验默认地址竞争、故障回滚和失效身份写保护。
 *
 * <p>类型：class；源文件：AddressBookTest.java</p>
 * <p>创建时间：2026-12-20 21:16:55</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@SpringBootTest
@ActiveProfiles({"staff-local","mall-local","address-local"})
@EnabledIfEnvironmentVariable(named="FLUXCORE_DAY3_TEST",matches="isolated")
class AddressBookTest {
    @Autowired AddressController controller;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate db;

    private int invoke(long owner,long epoch,String method,String path,String body) {
        var req = new MockHttpServletRequest(method,"/api/mall/addresses"+path);
        req.setAttribute(TraceId.KEY,"test");
        req.setContentType("application/json");
        req.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var profile = new MallAuthentication.ProfileData(Long.toString(owner),"test","测试");
        var auth = UsernamePasswordAuthenticationToken.authenticated(profile,null,List.of());
        auth.setDetails(epoch);
        return controller.addresses(req,auth).getStatusCode().value();
    }

    @Test
    void defaultRaceAndRollback() throws Exception {
        assertEquals("day3_user_test",db.queryForObject("SELECT DATABASE()",String.class));
        String login = "test_"+UUID.randomUUID();
        db.update("""
                INSERT INTO customer_account(login,display_name,password_hash,created_at,updated_at)
                VALUES(?,'测试','disabled-test-value',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """,login);
        long id = db.queryForObject("SELECT id FROM customer_account WHERE login=?",Long.class,login);
        String create = """
                {"version":"%d","recipient":"测试","phone":"138-0000-0000","province":"省",
                 "city":"市","district":"区","detail":"路","makeDefault":false}
                """;
        for (int i=0;i<2;i++) {
            assertEquals(200,invoke(id,0,"POST","",create.formatted(i)));
        }
        var ids = db.queryForList("SELECT id FROM shipping_address WHERE customer_id=? ORDER BY id",Long.class,id);
        assertEquals(2,ids.size());
        String query = "SELECT default_id FROM address_book WHERE customer_id=?";
        tx.executeWithoutResult(status -> {
            assertEquals(200,invoke(id,0,"PUT","/"+ids.getLast()+"/default","{\"version\":\"2\"}"));
            status.setRollbackOnly();
        });
        assertEquals(ids.getFirst(),db.queryForObject(query,Long.class,id));
        assertEquals(401,invoke(id,1,"POST","",create.formatted(2)));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CyclicBarrier(2);
            var jobs = ids.stream().map(key -> pool.submit(() -> {
                gate.await(5,TimeUnit.SECONDS);
                return invoke(id,0,"PUT","/"+key+"/default","{\"version\":\"2\"}");
            })).toList();
            assertEquals(Set.of(200,409),Set.of(jobs.getFirst().get(),jobs.getLast().get()));
        }
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM shipping_address WHERE customer_id=?",Integer.class,id));
    }
}
