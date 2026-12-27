package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.nio.file.*;

import static io.fluxcore.order.Checkout.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 在隔离库核对同号重放、超时、乱序释放及库存回执去重。
 *
 * <p>类型：class；源文件：OrderTransactionTest.java</p>
 * <p>创建时间：2026-12-20 21:49:20</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@EnabledIfEnvironmentVariable(named = "FLUXCORE_ORDER_TEST", matches = "isolated")
class OrderTransactionTest {
    @Test
    void releaseBeforeReservationAndDuplicateDelivery() throws Exception {
        Properties p = new Properties();
        try (var input = Files.newInputStream(Path.of(System.getenv("FLUXCORE_ORDER_SETTINGS")))) {
            p.load(input);
        }
        String url = p.getProperty("spring.datasource.url");
        assertTrue(url.matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/day3_order_test2?\\?.*"));
        var ds = new DriverManagerDataSource(url, p.getProperty("spring.datasource.username"), p.getProperty("spring.datasource.password"));
        var db = new JdbcTemplate(ds);
        assertTrue(Set.of("day3_order_test", "day3_order_test2").contains(db.queryForObject("SELECT DATABASE()", String.class)));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var json = new ObjectMapper().findAndRegisterModules();
        var store = new OrderStore(db, json, tx);
        var messages = new OrderMessages(db, store, tx, new TradeFlow(db, store, tx));
        var remote = mock(Checkout.class);
        var user = new Actor(999991L, "", "checkout_test", 0);
        var in = new Intent("DIRECT", "1", "1", null, "1", "1", 2);
        var quote = new Quote(in, new Shipping("示例", "13800000000", "省", "市", "区", "路"),
                List.of(new Line("1", "1", 2, "样品", Map.of(), 22900, 45800)), 45800);
        when(remote.quote(user, in)).thenThrow(new Failure(409, "ADDRESS_CHANGED")).thenReturn(quote);
        doThrow(io.fluxcore.security.AdminTokens.invalid()).doNothing().when(remote).verifyActor(user, true);
        tx.executeWithoutResult(t -> {
            t.setRollbackOnly();
            String id = (String) ((Map<?, ?>) store.preview(user.id(), quote)).get("previewId");
            assertEquals("ADDRESS_CHANGED", assertThrows(Failure.class,
                    () -> store.submit(user, id, remote)).getMessage());
            verify(remote, never()).verifyActor(any(), anyBoolean());
            assertNull(store.find(user.id(), id));
            assertThrows(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class,
                    () -> store.submit(user, id, remote));
            assertNull(store.find(user.id(), id));
            var accepted = store.submit(user, id, remote);
            verify(remote, times(2)).verifyActor(user, true);
            String no = accepted.receipt().orderNo();
            assertTrue(accepted.created());
            assertFalse(store.submit(user, id, remote).created());
            assertNull(store.find(user.id() + 1, id));
            db.update("UPDATE trade_order SET deadline_at=UTC_TIMESTAMP(6) WHERE order_no=?", no);
            messages.timeout();
            var release = result(json, db, no, "ReleaseInventory", "RELEASED", 2);
            messages.accept(release);
            assertEquals("CLOSING", store.find(user.id(), id).status());
            var reserve = result(json, db, no, "ReserveInventory", "RESERVED", 1);
            messages.accept(reserve);
            messages.accept(reserve);
            messages.accept(release);
            assertEquals("CLOSED", store.find(user.id(), id).status());
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM order_inbox WHERE order_no=?", Integer.class, no));
        });
    }

    @Test
    void dueAtPaymentDecisionClosesWithoutConfirmation() throws Exception {
        Properties p = new Properties();
        try (var input = Files.newInputStream(Path.of(System.getenv("FLUXCORE_ORDER_SETTINGS")))) {
            p.load(input);
        }
        String url = p.getProperty("spring.datasource.url");
        assertTrue(url.matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/day3_order_test2?\\?.*"));
        var ds = new DriverManagerDataSource(url, p.getProperty("spring.datasource.username"), p.getProperty("spring.datasource.password"));
        var db = new JdbcTemplate(ds);
        assertTrue(Set.of("day3_order_test", "day3_order_test2").contains(db.queryForObject("SELECT DATABASE()", String.class)));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var json = new ObjectMapper().findAndRegisterModules();
        var store = new OrderStore(db, json, tx);
        var messages = new OrderMessages(db, store, tx, new TradeFlow(db, store, tx));
        var remote = mock(Checkout.class);
        var user = new Actor(999991L, "", "checkout_test", 0);
        var in = new Intent("DIRECT", "1", "1", null, "1", "1", 2);
        var quote = new Quote(in, new Shipping("示例", "13800000000", "省", "市", "区", "路"),
                List.of(new Line("1", "1", 2, "样品", Map.of(), 22900, 45800)), 45800);
        when(remote.quote(user, in)).thenReturn(quote);
        tx.executeWithoutResult(t -> {
            t.setRollbackOnly();
            String id = (String) ((Map<?, ?>) store.preview(user.id(), quote)).get("previewId");
            var accepted = store.submit(user, id, remote);
            String no = accepted.receipt().orderNo();
            messages.accept(result(json, db, no, "ReserveInventory", "RESERVED", 1));
            var flow = new TradeFlow(db, store, tx);
            assertEquals(202, flow.request(user.id(), no, false, "test"));
            assertEquals(200, flow.request(user.id(), no, false, "test"));
            String pm = db.queryForObject("SELECT payment_no FROM trade_order WHERE order_no=?", String.class, no);
            String command = db.queryForObject("SELECT event_id FROM order_outbox WHERE order_no=? AND event_type='StartPayment'", String.class, no);
            db.update("UPDATE trade_order SET deadline_at=UTC_TIMESTAMP(6) WHERE order_no=?", no);
            var success = json.valueToTree(Map.of("eventId", UUID.randomUUID().toString(), "aggregateId", no,
                    "eventType", "PaymentSucceeded", "schemaVersion", 1, "aggregateVersion", 2, "traceId", "paymentTest",
                    "payload", Map.of("orderNo", no, "paymentNo", pm, "amountCent", 45800, "currency", "CNY",
                            "transactionNo", "TX" + "1".repeat(32), "paidAt", java.time.Instant.now().toString(), "startCommandId", command)));
            flow.result(success);
            flow.result(success);
            var detail = (Map<?, ?>) store.detail(user.id(), no);
            assertEquals("CLOSING", detail.get("status"));
            assertEquals("PAYMENT_TIMEOUT", detail.get("closeReason"));
            assertEquals("REVIEW", detail.get("paymentState"));
            assertEquals(Set.of("ReserveInventory", "StartPayment", "ClosePayment", "ReleaseInventory"),
                    new HashSet<>(db.queryForList("SELECT event_type FROM order_outbox WHERE order_no=?", String.class, no)));
        });
    }

    private JsonNode result(ObjectMapper json, JdbcTemplate db, String no, String command, String state, int v) {
        String id = db.queryForObject("SELECT event_id FROM order_outbox WHERE order_no=? AND event_type=?", String.class, no, command);
        return json.valueToTree(Map.of("eventId", UUID.randomUUID().toString(), "eventType", v == 1 ? "InventoryReserved" : "InventoryReleased",
                "aggregateId", no, "aggregateVersion", v, "schemaVersion", 1, "payload", Map.of("commandId", id, "state", state,
                        "orderId", no, "lines", List.of(Map.of("skuId", 1, "quantity", 2)))));
    }

    @Test
    void promotionAndStockMustBothSucceed() throws Exception {
        Properties p = new Properties();
        try (var input = Files.newInputStream(Path.of(System.getenv("FLUXCORE_ORDER_SETTINGS")))) {
            p.load(input);
        }
        String url = p.getProperty("spring.datasource.url");
        assertTrue(url.matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/day3_order_test2?\\?.*"));
        var ds = new DriverManagerDataSource(url, p.getProperty("spring.datasource.username"), p.getProperty("spring.datasource.password"));
        var db = new JdbcTemplate(ds);
        assertTrue(Set.of("day3_order_test", "day3_order_test2").contains(db.queryForObject("SELECT DATABASE()", String.class)));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var json = new ObjectMapper().findAndRegisterModules();
        var store = new OrderStore(db, json, tx);
        var messages = new OrderMessages(db, store, tx, new TradeFlow(db, store, tx));
        var remote = mock(Checkout.class);
        var user = new Actor(999991L, "", "checkout_test", 0);
        String benefit = UUID.randomUUID().toString(), campaign = UUID.randomUUID().toString();
        var intent = new Intent("DIRECT","1","1",null,"1","1",2,benefit);
        var base = new Quote(intent,new Shipping("示例","13800000000","省","市","区","路"),
                List.of(new Line("1","1",2,"样品",Map.of(),22900,45800)),45800);
        var coupon = json.createObjectNode().put("benefitId",benefit).put("campaignId",campaign)
                .put("kind","COUPON").put("title","满减").put("ruleVersion","2").put("state","AVAILABLE")
                .put("expiresAt",java.time.Instant.now().plusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
        var rule = coupon.putObject("rule").put("thresholdCent",20000).put("reductionCent",3000);
        var quote = discounted(base,coupon);
        assertEquals(42800,quote.amountCent());
        assertEquals(17000,discounted(new Quote(intent,base.shipping(),base.lines(),20000),coupon).amountCent());
        assertThrows(Failure.class,() -> discounted(new Quote(intent,base.shipping(),base.lines(),19999),coupon));
        rule.put("reductionCent",20000);
        assertEquals(0,discounted(new Quote(intent,base.shipping(),base.lines(),20000),coupon).amountCent());
        coupon.put("kind","FLASH");
        rule.put("saleCent",15900).put("productId","1").put("skuId","1");
        assertThrows(Failure.class,() -> discounted(base,coupon));
        assertEquals(15900,discounted(new Quote(new Intent("DIRECT","1","1",null,"1","1",1,benefit),
                base.shipping(),base.lines(),22900),coupon).amountCent());
        when(remote.quote(user,intent)).thenReturn(quote);
        for (boolean stockFirst : List.of(true,false)) {
            tx.executeWithoutResult(t -> {
                t.setRollbackOnly();
                var preview = (Map<?,?>)store.preview(user.id(),quote);
                String id = preview.get("previewId").toString();
                String no = store.submit(user,id,remote).receipt().orderNo();
                String hold = db.queryForObject("SELECT event_id FROM order_outbox WHERE event_type='HoldBenefit' AND order_no=?",String.class,no);
                var payload = json.createObjectNode().put("orderNo",no).put("customerId",Long.toString(user.id()))
                        .put("benefitId",benefit).put("campaignId",campaign).put("holdCommandId",hold)
                        .put("commandId",hold).put("lockVersion",2).put("result","HELD").put("reason","OK")
                        .put("subtotalCent",45800).put("discountCent",3000).put("amountCent",42800);
                var event = json.createObjectNode().put("eventId",UUID.randomUUID().toString()).put("aggregateId",no)
                        .put("traceId","test").put("eventType","BenefitHeld").put("schemaVersion",1).put("aggregateVersion",1);
                event.set("payload",payload);
                var stock = result(json,db,no,"ReserveInventory","RESERVED",1);
                if (stockFirst) {
                    messages.accept(stock);
                } else {
                    BenefitFlow.result(db,store,tx,event);
                }
                assertEquals("CREATING",store.find(user.id(),id).status());
                BenefitFlow.result(db,store,tx,event);
                messages.accept(stock);
                assertEquals("PENDING_PAYMENT",store.find(user.id(),id).status());
                var flow = new TradeFlow(db,store,tx);
                assertEquals(202,flow.request(user.id(),no,true,"test"));
                messages.accept(result(json,db,no,"ReleaseInventory","RELEASED",2));
                assertEquals("CLOSING",store.find(user.id(),id).status());
                String release = db.queryForObject("SELECT event_id FROM order_outbox WHERE event_type='ReleaseBenefit' AND order_no=?",String.class,no);
                event.put("eventId",UUID.randomUUID().toString()).put("eventType","BenefitReleased").put("aggregateVersion",2);
                payload.put("result","RELEASED").put("commandId",release).put("lockVersion",3);
                BenefitFlow.result(db,store,tx,event);
                assertEquals("CLOSED",store.find(user.id(),id).status());
                assertFalse(store.encode(store.detail(null,no)).contains(benefit));
                assertFalse(store.encode(store.detail(user.id(),no)).contains(campaign));
            });
        }
    }
}
