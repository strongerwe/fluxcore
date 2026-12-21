package io.fluxcore.order;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.reliable.MessageConflict;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;

import static io.fluxcore.order.OrderStore.one;
import static io.fluxcore.order.Checkout.Failure;

/**
 * 按订单行锁裁决支付、取消和到期并登记后续命令。
 *
 * <p>类型：class；源文件：TradeFlow.java</p>
 * <p>创建时间：2026-12-21 09:59:23</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Component
@Profile("order-local")
class TradeFlow {
    private final JdbcTemplate db;
    private final OrderStore store;
    private final TransactionTemplate tx;

    TradeFlow(JdbcTemplate db, OrderStore store, TransactionTemplate tx) {
        this.db = db;
        this.store = store;
        this.tx = tx;
    }

    private record Trade(String no, long owner, String status, String stock, long version, String payment,
                         long amount, Timestamp deadline, String reason, String paymentState) {
    }

    private Trade lock(String no) {
        return db.query("SELECT * FROM trade_order WHERE order_no=? FOR UPDATE", (r, n) -> new Trade(no,
                        r.getLong("customer_id"), r.getString("status"), r.getString("stock_state"), r.getLong("version"),
                        r.getString("payment_no"), r.getLong("amount_cent"), r.getTimestamp("deadline_at"),
                        r.getString("close_reason"), r.getString("payment_state")), no)
                .stream().findFirst().orElseThrow(() -> new Failure(404, "NOT_FOUND"));
    }

    // 取锁后另发语句，避免使用等待锁之前的语句时间。
    private boolean expired(Trade t) {
        return t.deadline != null && db.queryForObject("SELECT UTC_TIMESTAMP(6)>=?", Boolean.class, t.deadline);
    }

    int request(long owner, String no, boolean cancel, String trace) {
        int status = tx.execute(x -> {
            Trade t = lock(no);
            if (t.owner != owner) {
                throw new Failure(404, "NOT_FOUND");
            }
            if (cancel ? "USER_CANCELLED".equals(t.reason) : t.payment != null) {
                return 200;
            }
            if (!"PENDING_PAYMENT".equals(t.status) || !"RESERVED".equals(t.stock)) {
                throw new Failure(409, "ORDER_STATE_CONFLICT");
            }
            if (expired(t)) {
                close(t, "PAYMENT_TIMEOUT", trace);
                return 409;
            }
            if (cancel) {
                close(t, "USER_CANCELLED", trace);
            } else {
                String payment = "PM" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
                one(db.update("""
                        UPDATE trade_order SET payment_state='PROCESSING',payment_no=?,version=version+1,updated_at=UTC_TIMESTAMP(6)
                        WHERE order_no=? AND version=? AND status='PENDING_PAYMENT' AND payment_state='NONE' AND stock_state='RESERVED'
                        """, payment, no, t.version));
                paymentCommand(t, payment, trace, null);
            }
            return 202;
        });
        if (status == 409) {
            throw new Failure(409, "ORDER_EXPIRED");
        }
        return status;
    }

    void expire(String no) {
        Trade t = lock(no);
        if (t.status.equals("PENDING_PAYMENT") && expired(t)) {
            close(t, "PAYMENT_TIMEOUT", UUID.randomUUID().toString());
        }
    }

    private void close(Trade t, String reason, String trace) {
        one(db.update("""
                UPDATE trade_order SET status='CLOSING',close_reason=?,version=version+1,updated_at=UTC_TIMESTAMP(6),deadline_at=NULL
                WHERE order_no=? AND status='PENDING_PAYMENT' AND version=?
                """, reason, t.no, t.version));
        store.command(t.no, t.version + 1, trace, List.of());
        BenefitFlow.finish(db,store,t.no,t.version+1,trace,false);
        if (t.payment != null) {
            paymentCommand(t, t.payment, trace, reason);
        }
    }

    private String commandId(String no, String type) {
        return db.queryForObject("SELECT event_id FROM order_outbox WHERE order_no=? AND event_type=?", String.class, no, type);
    }

    private void paymentCommand(Trade t, String payment, String trace, String reason) {
        String id = UUID.randomUUID().toString();
        var body = new LinkedHashMap<String, Object>();
        body.put("commandId", id);
        body.put("orderNo", t.no);
        body.put("paymentNo", payment);
        body.put("currency", "CNY");
        body.put("amountCent", t.amount);
        body.put("expiresAt", t.deadline.toInstant().toString());
        if (reason != null) {
            body.put("startCommandId", commandId(t.no, "StartPayment"));
            body.put("reason", reason);
        }
        emit(t, trace, id, reason == null ? "StartPayment" : "ClosePayment", body);
    }

    private void emit(Trade t, String trace, String id, String type, Map<String, ?> body) {
        var e = new EventEnvelope<>(id, type, t.no, t.version + 1, Instant.now(), trace, 1, body);
        one(db.update("""
                INSERT INTO order_outbox(event_id,order_no,event_type,envelope,created_at,due_at)
                VALUES(?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, id, t.no, type, store.encode(e)));
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("支付结果不匹配");
        }
    }

    void result(JsonNode e) {
        String no = e.path("aggregateId").asText(), id = e.path("eventId").asText(), trace = e.path("traceId").asText();
        try {
            tx.executeWithoutResult(x -> apply(e, no, id, trace));
        } catch (IllegalArgumentException | Failure | org.springframework.dao.EmptyResultDataAccessException ex) {
            MessageConflict.record(db, e.toString(), id, no, trace, "PAYMENT_RESULT_CONFLICT");
        }
    }

    private void apply(JsonNode e, String no, String id, String trace) {
        String type = e.path("eventType").asText();
        boolean success = "PaymentSucceeded".equals(type);
        require((success || "PaymentClosed".equals(type)) && no.matches("FC[A-F0-9]{32}")
                && UUID.fromString(id).toString().equals(id) && trace.matches("[A-Za-z0-9_-]{1,64}")
                && e.path("schemaVersion").asInt() == 1 && e.path("aggregateVersion").asLong() > 0);
        var t = lock(no);
        var b = e.path("payload");
        require(no.equals(b.path("orderNo").asText()) && t.payment != null && t.payment.equals(b.path("paymentNo").asText())
                && b.path("amountCent").isIntegralNumber() && b.path("amountCent").canConvertToLong()
                && t.amount == b.path("amountCent").longValue() && "CNY".equals(b.path("currency").asText())
                && commandId(no, "StartPayment").equals(b.path("startCommandId").asText()));
        var history = db.queryForList("SELECT envelope FROM order_payment_inbox WHERE event_id=? OR payment_no=?", String.class, id, t.payment);
        if (!history.isEmpty()) {
            require(history.size() == 1 && store.decode(history.getFirst(), JsonNode.class).equals(e));
            if (!db.queryForObject("SELECT status='WAIT_TIME' FROM order_payment_inbox WHERE event_id=?", Boolean.class, id)) {
                return;
            }
        }
        if (!success && b.hasNonNull("closeCommandId")) {
            require(commandId(no, "ClosePayment").equals(b.path("closeCommandId").asText()));
        }
        boolean pending = t.status.equals("PENDING_PAYMENT");
        boolean timeout = pending && expired(t);
        boolean wait = pending && !timeout && !success;
        if (history.isEmpty()) {
            one(db.update("""
                    INSERT INTO order_payment_inbox VALUES(?,?,?,?,?,UTC_TIMESTAMP(6),?)
                    """, id, no, t.payment, type, store.encode(e), wait ? "WAIT_TIME" : "APPLIED"));
        }
        if (wait) {
            return;
        }
        if (!history.isEmpty()) {
            one(db.update("UPDATE order_payment_inbox SET status='APPLIED' WHERE event_id=?", id));
        }
        if (timeout) {
            close(t, "PAYMENT_TIMEOUT", trace);
            t = lock(no);
        }
        boolean closing = Set.of("CLOSING", "CLOSED").contains(t.status);
        require(t.paymentState.equals("PROCESSING") && (closing || pending));
        if (!success) {
            require(closing);
            one(db.update("UPDATE trade_order SET payment_state='CLOSED',version=version+1,updated_at=UTC_TIMESTAMP(6) WHERE order_no=? AND version=?", no, t.version));
            return;
        }
        require(b.path("transactionNo").asText().matches("TX[A-F0-9]{32}"));
        Timestamp paid;
        try {
            paid = Timestamp.from(Instant.parse(b.path("paidAt").asText()));
        } catch (java.time.DateTimeException ex) {
            throw new IllegalArgumentException(ex);
        }
        require(closing || "RESERVED".equals(t.stock));
        one(db.update("""
                UPDATE trade_order SET payment_state=?,paid_at=?,status=?,deadline_at=NULL,version=version+1,updated_at=UTC_TIMESTAMP(6)
                WHERE order_no=? AND version=? AND status=? AND payment_state='PROCESSING'
                """, closing ? "REVIEW" : "SUCCEEDED", paid, closing ? t.status : "PAID", no, t.version, t.status));
        if (closing) {
            MessageConflict.record(db, e.toString(), id, no, trace, "LATE_PAYMENT");
        } else {
            String command = UUID.randomUUID().toString();
            BenefitFlow.finish(db,store,no,t.version+1,trace,true);
            emit(t, trace, command, "ConfirmInventory", Map.of("orderId", no, "commandId", command, "lines", List.of()));
        }
    }

    @Scheduled(fixedDelay = 60000)
    void inspectClosed() {
        long stale = db.queryForObject("""
                SELECT COUNT(*) FROM trade_order WHERE status='CLOSED' AND payment_state='PROCESSING'
                  AND closed_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND
                """, Long.class);
        if (stale > 0) {
            org.slf4j.LoggerFactory.getLogger(TradeFlow.class).warn("关闭后支付结果待核对数={}", stale);
        }
    }

    @Scheduled(fixedDelay = 5000)
    void reconcile() {
        for (String body : db.queryForList("SELECT envelope FROM order_payment_inbox WHERE status='WAIT_TIME' ORDER BY received_at LIMIT 50", String.class)) {
            result(store.decode(body, JsonNode.class));
        }
        int benefits = !store.benefitsInstalled() ? 0 : db.update("""
                UPDATE trade_order SET benefit_review=true,version=version+1,updated_at=UTC_TIMESTAMP(6)
                WHERE status='PAID' AND benefit_state='REDEEMING' AND benefit_review=false
                AND paid_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND LIMIT 50
                """);
        if (benefits > 0) {
            org.slf4j.LoggerFactory.getLogger(TradeFlow.class).warn("权益核销待核对数={}",benefits);
        }
        int changed = db.update("""
                UPDATE trade_order SET stock_review=true,version=version+1,updated_at=UTC_TIMESTAMP(6)
                WHERE status='PAID' AND stock_state='RESERVED' AND stock_review=false AND paid_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND
                """);
        if (changed > 0) {
            org.slf4j.LoggerFactory.getLogger(TradeFlow.class).warn("待核对确认数={}", changed);
        }
    }
}
