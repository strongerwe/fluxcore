package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.reliable.*;
import java.util.*;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 按原命令与案件版本核对退款、库存回补回执。
 *
 * <p>类型：class；源文件：SaleResults.java</p>
 * <p>创建时间：2026-12-30 14:49:46</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Component
@Profile("order-local & payment-local & fulfillment-local & after-sales-local")
class SaleResults implements AutoCloseable {
    private final AfterSales sales;
    private final FulfillmentMapper orders;
    private final ObjectMapper json;
    private final ReliableChannel refunds;
    private final ReliableChannel restocks;

    SaleResults(AfterSales sales,FulfillmentMapper orders,ObjectMapper json,TransactionTemplate tx,Environment env) throws Exception {
        this.sales=sales;
        this.orders=orders;
        this.json=json;
        refunds=sales.transport().channel(tx,env,ReliableChannel.Lane.ORDER_REFUND,Set.of("PaymentRefunded","RefundConflict"),e->handle(e,true));
        try {
            restocks=sales.transport().channel(tx,env,ReliableChannel.Lane.ORDER_RESTOCK,Set.of("OrderRestocked","RestockConflict"),e->handle(e,false));
        } catch (Exception ex) {
            refunds.close();
            throw ex;
        }
    }

    private void handle(JsonNode e,boolean refund) {
        var b=e.path("payload");
        String no=b.path("orderNo").asText(), sale=e.path("aggregateId").asText(), trace=e.path("traceId").asText();
        String type=e.path("eventType").asText(), before=refund?"REFUNDING":"RESTOCKING";
        long version=e.path("aggregateVersion").asLong();
        orders.lockOrder(no,null);
        var rows=sales.database().queryForList("""
                SELECT a.order_id,x.envelope FROM after_sale a JOIN after_sale_outbox x ON x.case_no=a.case_no
                WHERE a.order_no=? AND a.case_no=? AND a.state=? AND a.version=? AND x.event_type=? AND x.event_id=? FOR UPDATE
                """,no,sale,before,version,refund?"RefundPayment":"RestockOrder",e.path("commandId").asText());
        if (rows.isEmpty()) {
            sales.transport().conflict(e,"UNMATCHED_RESULT");
            return;
        }
        JsonNode original;
        try {
            original=json.readTree(rows.getFirst().get("envelope").toString()).path("payload");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        boolean ok=!type.endsWith("Conflict") && b.path("refundNo").asText().matches("RF[A-F0-9]{32}");
        for (var field:original.properties()) {
            ok &= field.getValue().equals(b.path(field.getKey()));
        }
        Instant at=null;
        try {
            at=Instant.parse(b.path("at").asText());
        } catch (java.time.DateTimeException ex) {
            ok=false;
        }
        String next=ok?(refund?"RESTOCKING":"COMPLETED"):"REVIEW";
        if (!ok) {
            sales.transport().conflict(e,"RESULT_CONFLICT");
        }
        SaleEvents.one(sales.database().update("UPDATE after_sale SET version=version+1,state=?,updated_at=UTC_TIMESTAMP(6),"
                +(ok?(refund?"refund_at":"restocked_at"):"review_stage")+"=? WHERE case_no=? AND state=? AND version=?",
                next,ok?Timestamp.from(at):before,sale,before,version));
        sales.audit(sale,0,"SYSTEM",e.path("eventId").asText(),type,before,next,ok?null:"CONFLICT",SaleEvents.hash(e),trace);
        if (refund && ok) {
            var lines=orders.lines((Long)rows.getFirst().get("order_id")).stream()
                    .sorted(Comparator.comparingLong(l->Long.parseLong(l.skuId())))
                    .map(l->Map.of("skuId",l.skuId(),"quantity",l.quantity())).toList();
            sales.transport().send("RestockOrder",sale,version+1,null,trace,
                    Map.of("orderNo",no,"refundNo",b.get("refundNo").asText(),"lines",lines));
        }
    }

    @Scheduled(fixedDelay=300)
    void publish() {
        refunds.publish();
        restocks.publish();
    }

    @Override
    public void close() {
        refunds.close();
        restocks.close();
    }
}
