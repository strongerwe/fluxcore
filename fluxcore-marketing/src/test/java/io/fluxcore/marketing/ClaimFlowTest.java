package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import com.zaxxer.hikari.HikariDataSource;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static io.fluxcore.marketing.Campaigns.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 在隔离中间件验证断点恢复、领取上限、重复发放与归属。
 *
 * <p>类型：class；源文件：ClaimFlowTest.java</p>
 * <p>创建时间：2026-12-21 12:04:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@EnabledIfEnvironmentVariable(named="FLUXCORE_MARKETING_MQ_TEST",matches="isolated")
class ClaimFlowTest {
    @Test
    void acceptanceAndGrant() throws Exception {
        var props = CampaignsTest.settings();
        assertEquals("19876",props.getProperty("fluxcore.mq.port"));
        var env = new StandardEnvironment();
        env.getPropertySources().addFirst(new PropertiesPropertySource("isolated",props));
        var config = new RedisStandaloneConfiguration("127.0.0.1",Integer.parseInt(props.getProperty("spring.data.redis.port")));
        assertNotEquals(6379,config.getPort());
        config.setPassword(props.getProperty("spring.data.redis.password"));
        var factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        var redis = new StringRedisTemplate(factory);
        var json = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        try (var ds = new HikariDataSource()) {
            ds.setJdbcUrl(props.getProperty("spring.datasource.url"));
            ds.setUsername(props.getProperty("spring.datasource.username"));
            ds.setPassword(props.getProperty("spring.datasource.password"));
            ds.setTransactionIsolation("TRANSACTION_READ_COMMITTED");
            ds.setConnectionTimeout(15000);
            var db = new JdbcTemplate(ds);
            try (var c = new Campaigns(db,new TransactionTemplate(new DataSourceTransactionManager(ds)),json)) {
                var gate = new ClaimGate(c,redis);
                var q = new MarketingQueries(db);
                var claims = new Claims(c,q,gate,json);
                for (boolean flash : List.of(false,true)) {
                    var draft = new CampaignsTest().draft(100);
                    var receipt = (Receipt)c.save(1,"CREATE",null,draft,uuid(),() -> {}).data();
                    String key = receipt.campaignId();
                    if (flash) {
                        db.update("""
                            UPDATE campaign SET kind='FLASH',threshold_cent=NULL,reduction_cent=NULL,use_until=NULL,
                            product_id=21,sku_id=31,sale_cent=15900,stage='PUBLISHED',rule_version=2,version=2
                            WHERE id=? AND stage='DRAFT'
                            """,key);
                    } else {
                        c.save(1,"PUBLISH",key,json.createObjectNode().put("version","1").put("requestId",uuid()),uuid(),() -> {});
                    }
                    db.update("UPDATE campaign SET start_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?",key);
                    gate.rebuild(key);
                    var window = gate.window(key,false);
                    String token = uuid();
                    assertEquals(1,gate.take(window,5501,"local-"+key,token));
                    assertEquals(-1,gate.take(window,5501,"local-"+key,uuid()));
                    assertEquals(429,assertThrows(Problem.class,() -> gate.take(window,5501,"local-"+key,uuid())).status);
                    redis.opsForZSet().add(window.keys().get(2),token,1);
                    gate.rebuild(key);
                    assertTrue(gate.window(key,false).epoch()>window.epoch());
                    gate.finish(window,5501,token,true);
                    assertEquals("100",redis.opsForValue().get(gate.window(key,false).keys().getFirst()));
                    var start = new CountDownLatch(1);
                    var times = new ConcurrentLinkedQueue<Long>();
                    try (var nodeA = new FlashReview(q,gate);
                         var nodeB = new FlashReview(q,gate);
                         var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                        var requests = new ArrayList<Future<Integer>>();
                        for (long i=1;i<=1000;i++) {
                            long buyer = i;
                            requests.add(pool.submit(() -> {
                                start.await();
                                long begin = System.nanoTime();
                                try {
                                    var node = buyer%2==0 ? nodeA : nodeB;
                                    try {
                                        return claims.submitAsync(buyer,key,"test-"+key+"-"+buyer,uuid(),node).join().status();
                                    } catch (CompletionException e) {
                                        if (e.getCause() instanceof Problem problem) {
                                            throw problem;
                                        }
                                        throw e;
                                    }
                                } catch (Problem e) {
                                    assertTrue(Set.of("CLAIM_UNKNOWN","SOLD_OUT").contains(e.getMessage()),e.getMessage());
                                    return e.status;
                                } finally {
                                    times.add((System.nanoTime()-begin)/1000000);
                                }
                            }));
                        }
                        start.countDown();
                        var counts = new TreeMap<Integer,Integer>();
                        for (var request : requests) {
                            counts.merge(request.get(45,TimeUnit.SECONDS),1,Integer::sum);
                        }
                        System.out.println("flash="+flash+" counts="+counts+" p95ms="+times.stream().sorted().toList().get(949));
                        assertEquals(100,counts.get(202));
                        long owner = db.queryForObject("SELECT MIN(customer_id) FROM claim WHERE campaign_id=?",Long.class,key);
                        var original = q.claim(owner,key);
                        for (int i=0;i<100;i++) {
                            assertEquals(original,claims.submit(owner,key,"duplicate",uuid()).data());
                        }
                        assertNull(q.claim(5501,key));
                        if (flash) {
                            assertEquals(Map.of("outcome","RECORDED","claim",original),q.feedback(owner,key));
                            assertEquals(Map.of("outcome","SOLD_OUT"),q.feedback(5501,key));
                            var snapshot = q.snapshot(key,Set.of(owner,5501L));
                            assertEquals(Set.of(owner),snapshot.records().keySet());
                            assertEquals(0,snapshot.left());
                        } else {
                            assertEquals(404,assertThrows(Problem.class,() -> q.feedback(owner,key)).status);
                        }
                    }
                    assertEquals(100,db.queryForObject("SELECT queued FROM campaign WHERE id=?",Integer.class,key));
                    c.save(1,"STOP",key,json.createObjectNode().put("version","2").put("requestId",uuid()),uuid(),() -> {});
                    try (var mq = new GrantTransport(c,claims,json,env)) {
                        for (int i=0;i<120;i++) {
                            mq.publish();
                            if (db.queryForObject("SELECT issued FROM campaign WHERE id=?",Integer.class,key)==100) {
                                break;
                            }
                            Thread.sleep(250);
                        }
                    }
                    assertEquals(100,db.queryForObject("SELECT issued FROM campaign WHERE id=?",Integer.class,key));
                    var events = db.queryForList("""
                        SELECT o.envelope FROM marketing_outbox o JOIN claim x ON o.aggregate_id=x.id
                        WHERE x.campaign_id=?
                        """,String.class,key);
                    assertEquals(100,events.size());
                    for (var event : events) {
                        claims.grant(json.readTree(event));
                    }
                    assertEquals(100,db.queryForObject("SELECT COUNT(DISTINCT customer_id) FROM benefit WHERE campaign_id=?",Integer.class,key));
                    assertEquals(0,db.queryForObject("SELECT queued FROM campaign WHERE id=?",Integer.class,key));
                    var row = db.queryForMap("SELECT id,customer_id FROM benefit WHERE campaign_id=? LIMIT 1",key);
                    var benefit = row.get("id").toString();
                    long customer = ((Number)row.get("customer_id")).longValue();
                    assertNotNull(q.benefit(customer,benefit));
                    exerciseBindings(new BenefitCommands(c,claims,json),json,q,key,benefit,customer,flash);
                    assertEquals(404,assertThrows(Problem.class,() -> q.benefit(5501,benefit)).status);
                }
            }
        } finally {
            factory.destroy();
        }
    }

    private static void exerciseBindings(BenefitCommands commands,ObjectMapper json,MarketingQueries q,
                                         String key,String benefit,long owner,boolean flash) {
        var base = json.createObjectNode().put("benefitId",benefit).put("campaignId",key).put("customerId",""+owner);
        var price = base.deepCopy().put("ruleVersion","2").put("source","DIRECT").put("skuId","31").put("quantity",1)
                .put("subtotalCent",22900).put("amountCent",flash ? 15900 : 19900).put("discountCent",flash ? 7000 : 3000)
                .put("holdUntil",java.time.Instant.now().plusSeconds(60).toString());
        var order = "FC"+uuid().replace("-","").toUpperCase(Locale.ROOT);
        var second = "FC"+uuid().replace("-","").toUpperCase(Locale.ROOT);
        var third = "FC"+uuid().replace("-","").toUpperCase(Locale.ROOT);
        var early = "FC"+uuid().replace("-","").toUpperCase(Locale.ROOT);
        var hold = uuid();
        var earlyId = uuid();
        var last = uuid();
        var envelope = json.createObjectNode().put("traceId","binding").put("aggregateVersion",1).put("schemaVersion",1);
        java.util.function.BiFunction<String,String,JsonNode> lock = (no,id) -> envelope.deepCopy()
                .put("eventType","HoldBenefit").put("eventId",id).put("aggregateId",no).set("payload",price.deepCopy().put("orderNo",no));
        java.util.function.BiFunction<String,String,JsonNode> unlock = (no,id) -> envelope.deepCopy()
                .put("eventType","ReleaseBenefit").put("eventId",uuid()).put("aggregateId",no)
                .set("payload",base.deepCopy().put("orderNo",no).put("holdCommandId",id));
        commands.receive(unlock.apply(early,earlyId));
        commands.receive(lock.apply(early,earlyId));
        assertEquals("AVAILABLE",json.valueToTree(q.benefit(owner,benefit)).path("state").asText());
        commands.receive(lock.apply(order,hold));
        commands.receive(lock.apply(second,uuid()));
        assertEquals(order,json.valueToTree(q.benefit(owner,benefit)).path("orderNo").asText());
        var release = unlock.apply(order,hold);
        commands.receive(release);
        commands.receive(lock.apply(third,last));
        commands.receive(release);
        assertEquals(third,json.valueToTree(q.benefit(owner,benefit)).path("orderNo").asText());
        var use = (com.fasterxml.jackson.databind.node.ObjectNode)unlock.apply(third,last);
        use.put("eventType","RedeemBenefit");
        commands.receive(use);
        commands.receive(use);
        assertEquals("USED",json.valueToTree(q.benefit(owner,benefit)).path("state").asText());
    }
}
