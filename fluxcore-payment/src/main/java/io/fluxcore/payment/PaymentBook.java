package io.fluxcore.payment;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.reliable.MessageConflict;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 在本地订单命令和模拟回调事务中登记支付流水及结果事件。
 *
 * <p>类型：class；源文件：PaymentBook.java</p>
 * <p>创建时间：2026-12-21 10:00:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Service
@Profile("payment-local")
class PaymentBook {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PaymentBook.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    PaymentBook(JdbcTemplate db, TransactionTemplate tx, ObjectMapper json) {
        this.db = db;
        this.tx = tx;
        this.json = json;
    }

    private static void require(boolean ok) {
        if (!ok) {
            throw new IllegalArgumentException("支付标识或金额冲突");
        }
    }

    private static void one(int rows) {
        if (rows != 1) {
            throw new IllegalStateException("支付状态更新冲突");
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    private record Bill(String order, String payment, String start, long amount, Instant expires, String state,
                        long version) {
        void verify(JsonNode b) {
            require(order.equals(b.path("orderNo").asText()) && payment.equals(b.path("paymentNo").asText())
                    && "CNY".equals(b.path("currency").asText()) && b.path("amountCent").isIntegralNumber()
                    && b.path("amountCent").canConvertToLong() && amount == b.path("amountCent").longValue());
        }
    }

    private Bill lock(String no) {
        return db.queryForObject("SELECT * FROM payment_order WHERE order_no=? FOR UPDATE", (r, n) ->
                new Bill(no, r.getString("payment_no"), r.getString("start_command_id"), r.getLong("amount_cent"),
                        r.getTimestamp("expires_at").toInstant(), r.getString("state"), r.getLong("version")), no);
    }

    private Instant now() {
        return db.queryForObject("SELECT UTC_TIMESTAMP(6)", Timestamp.class).toInstant();
    }

    void accept(JsonNode e) {
        String id = e.path("eventId").asText(), no = e.path("aggregateId").asText(), trace = e.path("traceId").asText();
        try {
            tx.executeWithoutResult(t -> command(e, id, no, trace));
        } catch (IllegalArgumentException | java.time.DateTimeException |
                 org.springframework.dao.DuplicateKeyException |
                 org.springframework.dao.EmptyResultDataAccessException ex) {
            MessageConflict.record(db, e.toString(), id, no, trace, "COMMAND_CONFLICT");
        }
    }

    private void command(JsonNode e, String id, String no, String trace) {
        var b = e.path("payload");
        String type = e.path("eventType").asText(), pm = b.path("paymentNo").asText();
        boolean close = type.equals("ClosePayment");
        String start = close ? b.path("startCommandId").asText() : id;
        require((close || type.equals("StartPayment")) && e.path("schemaVersion").asInt() == 1
                && e.path("aggregateVersion").asLong() > 0 && trace.matches("[A-Za-z0-9_-]{1,64}")
                && id.equals(b.path("commandId").asText()) && UUID.fromString(id).toString().equals(id)
                && UUID.fromString(start).toString().equals(start) && no.matches("FC[A-F0-9]{32}")
                && pm.matches("PM[A-F0-9]{32}") && no.equals(b.path("orderNo").asText())
                && b.path("amountCent").isIntegralNumber() && b.path("amountCent").canConvertToLong()
                && b.path("amountCent").longValue() >= 0 && "CNY".equals(b.path("currency").asText()));
        if (close) {
            require(!start.equals(id) && Set.of("USER_CANCELLED", "PAYMENT_TIMEOUT").contains(b.path("reason").asText()));
        }
        Instant expires = Instant.parse(b.path("expiresAt").asText());
        db.update("""
                INSERT INTO payment_order(payment_no,order_no,start_command_id,amount_cent,currency,expires_at,state,created_at,updated_at)
                VALUES(?,?,?,?,'CNY',?,'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE version=version
                """, pm, no, start, b.path("amountCent").longValue(), Timestamp.from(expires));
        var bill = lock(no);
        bill.verify(b);
        require(bill.start.equals(start) && bill.expires.equals(expires));
        var seen = db.queryForList("SELECT envelope FROM payment_inbox WHERE event_id=? OR (order_no=? AND event_type=?)", String.class, id, no, type);
        if (!seen.isEmpty()) {
            require(seen.size() == 1 && parse(seen.getFirst()).equals(e));
            return;
        }
        one(db.update("INSERT INTO payment_inbox VALUES(?,?,?,?,UTC_TIMESTAMP(6))", id, no, type, encode(e)));
        if (close) {
            one(db.update("UPDATE payment_order SET close_command_id=?,updated_at=UTC_TIMESTAMP(6) WHERE order_no=?", id, no));
        }
        if (!bill.state.equals("PENDING")) {
            return;
        }
        if (close || !now().isBefore(expires)) {
            finish(bill, trace, null, null, close ? id : null);
            db.update("UPDATE simulated_callback SET status='CANCELLED' WHERE payment_no=? AND status='PENDING'", pm);
            return;
        }
        String callback = UUID.randomUUID().toString();
        String txn = "TX" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        var task = Map.of("callbackId", callback, "transactionNo", txn, "orderNo", no, "paymentNo", pm,
                "currency", "CNY", "amountCent", bill.amount, "source", "SIMULATED", "traceId", trace);
        one(db.update("INSERT INTO simulated_callback(callback_id,payment_no,transaction_no,payload,status,due_at) VALUES(?,?,?,?,'PENDING',UTC_TIMESTAMP(6))",
                callback, pm, txn, encode(task)));
    }

    private void finish(Bill bill, String trace, String txn, Instant paid, String closeId) {
        boolean success = txn != null;
        one(db.update("""
                UPDATE payment_order SET state=?,paid_at=?,version=version+1,updated_at=UTC_TIMESTAMP(6)
                WHERE payment_no=? AND state='PENDING' AND version=?
                """, success ? "SUCCEEDED" : "CLOSED", success ? Timestamp.from(paid) : null, bill.payment, bill.version));
        var b = new LinkedHashMap<String, Object>();
        b.put("orderNo", bill.order);
        b.put("paymentNo", bill.payment);
        b.put("startCommandId", bill.start);
        b.put("amountCent", bill.amount);
        b.put("currency", "CNY");
        if (success) {
            b.put("transactionNo", txn);
            b.put("paidAt", paid.toString());
        } else {
            b.put("closeCommandId", closeId);
        }
        var e = new EventEnvelope<>(UUID.randomUUID().toString(), success ? "PaymentSucceeded" : "PaymentClosed",
                bill.order, bill.version + 1, Instant.now(), trace, 1, b);
        one(db.update("""
                INSERT INTO payment_outbox(event_id,order_no,event_type,envelope,created_at,due_at)
                VALUES(?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, e.eventId(), bill.order, e.eventType(), encode(e)));
    }

    void callback(String no, String id) {
        tx.executeWithoutResult(t -> {
            var bill = lock(no);
            var rows = db.queryForList("""
                    SELECT payload,transaction_no FROM simulated_callback WHERE payment_no=? AND callback_id=?
                    AND status='PENDING' AND due_at<=UTC_TIMESTAMP(6) FOR UPDATE
                    """, bill.payment, id);
            if (rows.isEmpty()) {
                return;
            }
            var row = rows.getFirst();
            String raw = row.get("payload").toString();
            var b = parse(raw);
            String txn = b.path("transactionNo").asText(), trace = b.path("traceId").asText();
            try {
                bill.verify(b);
                require("SIMULATED".equals(b.path("source").asText()) && id.equals(b.path("callbackId").asText())
                        && txn.equals(row.get("transaction_no")) && txn.matches("TX[A-F0-9]{32}")
                        && trace.matches("[A-Za-z0-9_-]{1,64}") && bill.state.equals("PENDING"));
            } catch (IllegalArgumentException ex) {
                MessageConflict.record(db, raw, id, no, trace, "INVALID_CALLBACK");
                one(db.update("UPDATE simulated_callback SET status='DEAD',last_error='INVALID_CALLBACK' WHERE callback_id=?", id));
                return;
            }
            Instant paid = now();
            boolean valid = paid.isBefore(bill.expires);
            if (valid) {
                one(db.update("INSERT INTO payment_ledger VALUES(?,?,?,?,?,'CNY',?,?)", txn, bill.payment, id, no, bill.amount, Timestamp.from(paid), trace));
            }
            finish(bill, trace, valid ? txn : null, valid ? paid : null, null);
            one(db.update("UPDATE simulated_callback SET status=? WHERE callback_id=?", valid ? "DONE" : "CANCELLED", id));
        });
    }

    @Scheduled(fixedDelay = 300)
    void simulate() {
        for (var row : db.queryForList("""
                SELECT callback_id,order_no,attempts FROM simulated_callback JOIN payment_order USING(payment_no)
                WHERE status='PENDING' AND due_at<=UTC_TIMESTAMP(6) ORDER BY due_at,callback_id LIMIT 50
                """)) {
            String id = row.get("callback_id").toString();
            try {
                callback(row.get("order_no").toString(), id);
            } catch (RuntimeException ex) {
                db.update("""
                        UPDATE simulated_callback SET status=IF(attempts>=5,'DEAD','PENDING'),
                        due_at=TIMESTAMPADD(SECOND,COALESCE(ELT(attempts+1,1,5,30,120,300),300),UTC_TIMESTAMP(6)),
                        last_error=?,attempts=attempts+1 WHERE callback_id=? AND attempts=? AND status='PENDING'
                        """, ex.getClass().getSimpleName(), id, row.get("attempts"));
                LOG.error("回调失败 id={} error={}", id, ex.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedDelay = 60000)
    void inspect() {
        var count = db.queryForObject("""
                SELECT (SELECT COUNT(*) FROM payment_outbox WHERE status='DEAD' OR
                    (status='PENDING' AND created_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND))
                    +(SELECT COUNT(*) FROM simulated_callback WHERE status='DEAD')
                    +(SELECT COUNT(*) FROM payment_order WHERE state='PENDING' AND expires_at<=UTC_TIMESTAMP(6))
                """, Long.class);
        if (count > 0) {
            LOG.warn("待核对模拟支付记录数={}", count);
        }
    }
}
