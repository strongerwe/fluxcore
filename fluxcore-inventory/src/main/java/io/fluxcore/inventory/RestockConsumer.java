package io.fluxcore.inventory;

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
 * 核实原确认扣减后按规格顺序整单回补库存。
 *
 * <p>类型：class；源文件：RestockConsumer.java</p>
 * <p>创建时间：2026-12-30 14:42:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Component
@Profile("after-sales-local & order-local & payment-local & inventory-local")
class RestockConsumer implements AutoCloseable {
    private final ReliableChannel channel;
    private final SaleEvents events;
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final ObjectMapper json;

    RestockConsumer(JdbcTemplate db, ObjectMapper json, Environment env, TransactionTemplate tx, Ledger ledger) throws Exception {
        this.db = db;
        this.ledger = ledger;
        this.json = json;
        events = new SaleEvents(db,json);
        channel = events.channel(tx,env,ReliableChannel.Lane.INVENTORY_RESTOCK,Set.of("RestockOrder"),this::handle);
    }

    private void handle(JsonNode e) {
        var body = e.path("payload");
        String order = body.get("orderNo").asText(), sale = e.get("aggregateId").asText();
        String cmd = e.get("commandId").asText(), trace = e.get("traceId").asText();
        if (!cmd.equals(e.get("eventId").asText())) {
            events.conflict(e,"RestockOrder_CHANGED");
            return;
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("orderNo",order);
        boolean applied = apply(body,order,sale,cmd,trace,result);
        if (!applied) {
            events.conflict(e,"RestockConflict");
        }
        result.put("at",java.time.Instant.now().toString());
        events.send(applied ? "OrderRestocked" : "RestockConflict",sale,e.get("aggregateVersion").asLong(),cmd,trace,result);
    }

    private boolean apply(JsonNode b,String order,String sale,String cmd,String trace,Map<String,Object> result) {
        String refund = b.path("refundNo").asText();
        var lines = b.path("lines");
        if (!refund.matches("RF[A-F0-9]{32}") || !lines.isArray() || lines.isEmpty()
                || !db.queryForList("SELECT state FROM reservation WHERE order_id=? FOR UPDATE",String.class,order).equals(List.of("CONFIRMED"))
                || !db.queryForList("SELECT case_no FROM after_sale_restock WHERE order_no=? OR refund_no=? OR case_no=? FOR UPDATE",
                    order,refund,sale).isEmpty()) {
            return false;
        }
        var expected = db.queryForList("""
                SELECT l.sku_id,l.quantity FROM reservation_line l WHERE l.order_id=?
                AND EXISTS (SELECT 1 FROM stock_movement m WHERE m.source_id=l.order_id AND m.kind='CONFIRM'
                AND m.sku_id=l.sku_id AND m.before_on_hand-m.after_on_hand=l.quantity) ORDER BY l.sku_id
                """,order);
        if (expected.size()!=lines.size() || lines.size()!=db.queryForObject(
                "SELECT COUNT(*) FROM reservation_line WHERE order_id=?",Integer.class,order)) {
            return false;
        }
        List<StockMapper.Row> locked = new ArrayList<>();
        for (int index=0; index<lines.size(); index++) {
            var line = lines.get(index);
            long sku = ((Number)expected.get(index).get("sku_id")).longValue();
            int qty = (Integer)expected.get(index).get("quantity");
            var row = ledger.stocks.lock(sku);
            if (!Long.toString(sku).equals(line.path("skuId").asText()) || !line.path("quantity").equals(json.valueToTree(qty))
                    || row==null || row.onHand()>999999999-qty) {
                return false;
            }
            locked.add(row);
        }
        SaleEvents.one(db.update("INSERT INTO after_sale_restock VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",
                sale,order,refund,cmd,SaleEvents.hash(b)));
        for (int index=0; index<locked.size(); index++) {
            var row = locked.get(index);
            var after = new StockMapper.Row(row.skuId(),row.productId(),row.onHand()+lines.get(index).get("quantity").asInt(),
                    row.reserved(),row.version()+1);
            ledger.change(row,after,"RESTOCK","system","AFTER_SALE",sale,trace);
        }
        result.put("refundNo",refund);
        result.put("lines",lines);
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
