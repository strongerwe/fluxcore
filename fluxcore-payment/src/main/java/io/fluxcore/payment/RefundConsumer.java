package io.fluxcore.payment;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.reliable.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 按原始成功支付流水记一次全额模拟退款。
 *
 * <p>类型：class；源文件：RefundConsumer.java</p>
 * <p>创建时间：2026-12-30 14:42:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Component
@Profile("after-sales-local & order-local & payment-local")
class RefundConsumer implements AutoCloseable {
    private final ReliableChannel channel;
    private final SaleEvents events;
    private final JdbcTemplate db;


    RefundConsumer(JdbcTemplate db, ObjectMapper json, Environment env, TransactionTemplate tx) throws Exception {
        this.db = db;

        events = new SaleEvents(db,json);
        channel = events.channel(tx,env,ReliableChannel.Lane.PAYMENT_REFUND,Set.of("RefundPayment"),this::handle);
    }

    private void handle(JsonNode e) {
        var body = e.path("payload");
        String order = body.get("orderNo").asText(), sale = e.get("aggregateId").asText();
        String cmd = e.get("commandId").asText(), trace = e.get("traceId").asText();
        if (!cmd.equals(e.get("eventId").asText())) {
            events.conflict(e,"RefundPayment_CHANGED");
            return;
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("orderNo",order);
        boolean applied = apply(body,order,sale,cmd,trace,result);
        if (!applied) {
            events.conflict(e,"RefundConflict");
        }
        result.put("at",java.time.Instant.now().toString());
        events.send(applied ? "PaymentRefunded" : "RefundConflict",sale,e.get("aggregateVersion").asLong(),cmd,trace,result);
    }

    private boolean apply(JsonNode b,String order,String sale,String cmd,String trace,Map<String,Object> result) {
        String payment = b.path("paymentNo").asText();
        long amount = b.path("amountCent").asLong();
        var bills = db.queryForList("""
                SELECT l.amount_cent FROM payment_ledger l JOIN payment_order p ON p.payment_no=l.payment_no
                WHERE l.payment_no=? AND l.order_no=? AND p.order_no=l.order_no AND p.state='SUCCEEDED'
                AND p.currency=l.currency AND l.currency='CNY' AND l.amount_cent=p.amount_cent FOR UPDATE
                """, Long.class,payment,order);
        if (amount<=0 || !b.path("amountCent").isIntegralNumber() || !b.path("amountCent").canConvertToLong()
                || !b.path("currency").asText().equals("CNY") || !bills.equals(List.of(amount))
                || !db.queryForList("SELECT refund_no FROM refund_ledger WHERE payment_no=? OR case_no=? FOR UPDATE",payment,sale).isEmpty()) {
            return false;
        }
        String refund = "RF" + UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        SaleEvents.one(db.update("INSERT INTO refund_ledger VALUES(?,?,?,?,?,?,'CNY',?,UTC_TIMESTAMP(6))",
                refund,sale,payment,order,cmd,amount,trace));
        result.put("refundNo",refund);
        result.put("paymentNo",payment);
        result.put("currency","CNY");
        result.put("amountCent",amount);
        return true;
    }

    @Scheduled(fixedDelay=300)
    void publish() {
        channel.publish();
    }

    @Override
    public void close() {
        channel.close();
    }
}
