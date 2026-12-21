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
        when(remote.quote(user, in)).thenReturn(quote);
        tx.executeWithoutResult(t -> {
            t.setRollbackOnly();
            String id = (String) ((Map<?, ?>) store.preview(user.id(), quote)).get("previewId");
            var accepted = store.submit(user, id, remote);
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
}
