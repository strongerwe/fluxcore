package io.fluxcore.payment;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 隔离验证模拟支付回调、零元单、提前关闭与异参隔离。
 *
 * <p>类型：class；源文件：PaymentBookTest.java</p>
 * <p>创建时间：2026-12-21 10:07:25</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@EnabledIfEnvironmentVariable(named = "FLUXCORE_PAYMENT_TEST", matches = "isolated")
class PaymentBookTest {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    @Test
    void replayAndEarlyClose() throws Exception {
        var settings = new Properties();
        try (var input = Files.newInputStream(Path.of(System.getenv("FLUXCORE_PAYMENT_SETTINGS")))) {
            settings.load(input);
        }
        String url = settings.getProperty("spring.datasource.url");
        assertTrue(url.matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/day3_payment_test[?].+"));
        var ds = new DriverManagerDataSource(url, settings.getProperty("spring.datasource.username"), settings.getProperty("spring.datasource.password"));
        var db = new JdbcTemplate(ds);
        assertEquals("day3_payment_test", db.queryForObject("SELECT DATABASE()", String.class));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var book = new PaymentBook(db, tx, json);
        for (String scenario : List.of("success", "earlyClose", "tamper", "expired")) {
            tx.executeWithoutResult(t -> {
                t.setRollbackOnly();
                String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
                String no = "FC" + suffix, pm = "PM" + suffix, id = UUID.randomUUID().toString();
                var payload = json.createObjectNode().put("orderNo", no).put("paymentNo", pm)
                        .put("currency", "CNY").put("amountCent", 0).put("commandId", id)
                        .put("expiresAt", Instant.now().plusSeconds(scenario.equals("expired") ? -5 : 120)
                                .truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString());
                var event = json.createObjectNode().put("aggregateId", no).put("traceId", "test")
                        .put("eventType", "StartPayment").put("eventId", id).put("aggregateVersion", 3).put("schemaVersion", 1);
                event.set("payload", payload);
                String closeId = UUID.randomUUID().toString();
                var close = event.deepCopy().put("eventId", closeId).put("eventType", "ClosePayment");
                close.set("payload", payload.deepCopy().put("startCommandId", id).put("commandId", closeId).put("reason", "USER_CANCELLED"));
                if (scenario.equals("earlyClose")) {
                    book.accept(close);
                }
                book.accept(event);
                book.accept(event);
                if (scenario.equals("success") || scenario.equals("tamper")) {
                    String cb = db.queryForObject("SELECT callback_id FROM simulated_callback WHERE payment_no=?", String.class, pm);
                    if (scenario.equals("tamper")) {
                        db.update("UPDATE simulated_callback SET payload=JSON_SET(payload,'$.amountCent',1) WHERE callback_id=?", cb);
                    }
                    book.callback(no, cb);
                    book.callback(no, cb);
                    if (scenario.equals("success")) {
                        book.accept(close);
                    }
                }
                assertEquals(switch (scenario) {
                            case "success" -> "SUCCEEDED";
                            case "tamper" -> "PENDING";
                            default -> "CLOSED";
                        },
                        db.queryForObject("SELECT state FROM payment_order WHERE order_no=?", String.class, no));
                assertEquals(scenario.equals("success") ? 1 : 0, db.queryForObject("SELECT COUNT(*) FROM payment_ledger WHERE order_no=?", Integer.class, no));
                assertEquals(scenario.equals("tamper") ? 0 : 1, db.queryForObject("SELECT COUNT(*) FROM payment_outbox WHERE order_no=?", Integer.class, no));
                assertEquals(scenario.equals("tamper") ? 1 : 0, db.queryForObject("SELECT COUNT(*) FROM trade_message_conflict WHERE order_no=?", Integer.class, no));
            });
        }
    }
}
