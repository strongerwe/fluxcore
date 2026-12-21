package io.fluxcore.order;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.reliable.MessageConflict;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.*;
import static io.fluxcore.order.OrderStore.one;

/**
 * 在订单行锁内裁决权益回执并协调库存、取消与核销。
 *
 * <p>类型：class；源文件：BenefitFlow.java</p>
 * <p>创建时间：2026-12-21 12:06:17</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
final class BenefitFlow {
    private BenefitFlow() {}

    static void hold(JdbcTemplate db,OrderStore store,String no,long owner,Checkout.Quote quote,String trace) {
        var promo = quote.promotion();
        one(db.update("UPDATE trade_order SET promotion=?,benefit_state='HOLDING' WHERE order_no=? AND benefit_state='NONE'",
                store.encode(promo),no));
        var until = db.queryForObject("SELECT deadline_at FROM trade_order WHERE order_no=?",java.sql.Timestamp.class,no);
        var body = new TreeMap<String,Object>();
        body.put("orderNo",no);
        body.put("benefitId",promo.benefitId());
        body.put("campaignId",promo.campaignId());
        body.put("customerId",Long.toString(owner));
        body.put("ruleVersion",promo.ruleVersion());
        body.put("source",quote.intent().source());
        if ("DIRECT".equals(quote.intent().source()) && quote.intent().quantity() == 1) {
            body.put("skuId",quote.intent().skuId());
            body.put("quantity",1);
        }
        body.put("subtotalCent",promo.subtotalCent());
        body.put("discountCent",promo.discountCent());
        body.put("amountCent",quote.amountCent());
        body.put("holdUntil",until.toInstant().toString());
        emit(db,store,no,1,trace,"HoldBenefit",body);
    }

    private static void emit(JdbcTemplate db,OrderStore store,String no,long version,String trace,String type,Object body) {
        String id = UUID.randomUUID().toString();
        var e = new EventEnvelope<>(id,type,no,version,Instant.now(),trace,1,body);
        one(db.update("""
            INSERT INTO order_outbox(event_id,order_no,event_type,envelope,created_at,due_at)
            VALUES(?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
            """,id,no,type,store.encode(e)));
    }

    static void finish(JdbcTemplate db,OrderStore store,String no,long version,String trace,boolean redeem) {
        if (!store.benefitsInstalled()) {
            return;
        }
        var state = db.queryForObject("SELECT benefit_state FROM trade_order WHERE order_no=?",String.class,no);
        if ("NONE".equals(state) || !redeem && Set.of("RELEASING","RELEASED","REJECTED").contains(state)) {
            return;
        }
        one(db.update("UPDATE trade_order SET benefit_state=? WHERE order_no=? AND benefit_state IN ('HOLDING','HELD') AND status=?",
                redeem ? "REDEEMING" : "RELEASING",no,redeem ? "PAID" : "CLOSING"));
        var hold = command(db,store,no,"HoldBenefit");
        var p = hold.path("payload");
        var body = new TreeMap<String,String>();
        for (String key : List.of("orderNo","benefitId","customerId","campaignId")) {
            body.put(key,p.path(key).asText());
        }
        body.put("holdCommandId",hold.path("eventId").asText());
        emit(db,store,no,version,trace,redeem ? "RedeemBenefit" : "ReleaseBenefit",body);
    }

    static void converge(JdbcTemplate db,OrderStore store,String no,String trace) {
        var row = db.queryForMap("""
            SELECT status,stock_state,benefit_state,version
            FROM trade_order WHERE order_no=? FOR UPDATE
            """,no);
        String stock = row.get("stock_state").toString(), benefit = row.get("benefit_state").toString();
        boolean rejected = stock.equals("REJECTED"), denied = benefit.equals("REJECTED");
        long version = ((Number)row.get("version")).longValue()+1;
        if ("CREATING".equals(row.get("status"))) {
            if (!rejected && !denied) {
                if (!"RESERVED".equals(stock) || !"HELD".equals(benefit)) {
                    return;
                }
                if (db.update("""
                    UPDATE trade_order SET status='PENDING_PAYMENT',version=version+1,updated_at=UTC_TIMESTAMP(6),
                    deadline_at=UTC_TIMESTAMP(6)+INTERVAL 15 MINUTE WHERE order_no=? AND status='CREATING'
                    AND stock_state='RESERVED' AND benefit_state='HELD' AND deadline_at>UTC_TIMESTAMP(6)
                    """,no)==1) {
                    return;
                }
            }
            one(db.update("""
                UPDATE trade_order SET status='CLOSING',updated_at=UTC_TIMESTAMP(6),
                version=version+1,close_reason=IF(deadline_at>UTC_TIMESTAMP(6),?,?),deadline_at=NULL WHERE order_no=? AND status='CREATING'
                """,rejected ? "INSUFFICIENT" : denied ? "BENEFIT_REJECTED" : "CREATE_TIMEOUT","CREATE_TIMEOUT",no));
            if (!rejected) {
                store.command(no,version,trace,List.of());
            }
            finish(db,store,no,version,trace,false);
        }
        db.update("""
            UPDATE trade_order SET status='CLOSED',version=version+1,updated_at=UTC_TIMESTAMP(6),closed_at=UTC_TIMESTAMP(6)
            WHERE order_no=? AND status='CLOSING' AND stock_state IN ('REJECTED','RELEASED')
            AND benefit_state IN ('REJECTED','RELEASED')
            """,no);
    }

    private static JsonNode command(JdbcTemplate db,OrderStore store,String no,String type) {
        var rows = db.queryForList("SELECT envelope FROM order_outbox WHERE order_no=? AND event_type=?",String.class,no,type);
        check(rows.size()==1);
        return store.decode(rows.getFirst(),JsonNode.class);
    }

    private static void check(boolean ok) {
        if (!ok) {
            throw new IllegalArgumentException("营销回执不匹配");
        }
    }

    static void result(JdbcTemplate db,OrderStore store,TransactionTemplate tx,JsonNode e) {
        String no = e.path("aggregateId").asText(), id = e.path("eventId").asText(),trace = e.path("traceId").asText();
        try {
            tx.executeWithoutResult(t -> {
                var p = e.path("payload");
                String type = e.path("eventType").asText();
                check(no.matches("FC[A-F0-9]{32}") && UUID.fromString(id).toString().equals(id)
                        && e.path("schemaVersion").asInt()==1 && no.equals(p.path("orderNo").asText()));
                var rows = db.queryForList("SELECT benefit_state FROM trade_order WHERE order_no=? FOR UPDATE",String.class,no);
                check(rows.size()==1);
                String before = rows.getFirst();
                String next = switch (type) {
                    case "BenefitHeld" -> "HELD";
                    case "BenefitRejected" -> "REJECTED";
                    case "BenefitReleased" -> "RELEASED";
                    case "BenefitRedeemed" -> "REDEEMED";
                    default -> throw new IllegalArgumentException();
                };
                var prior = db.queryForList("SELECT envelope FROM order_benefit_inbox WHERE event_id=? OR (aggregate_id=? AND event_type=?)",
                        String.class,id,no,type);
                if (!prior.isEmpty()) {
                    check(prior.size()==1 && store.decode(prior.getFirst(),JsonNode.class).equals(e));
                    return;
                }
                var hold = command(db,store,no,"HoldBenefit");
                var cmd = switch (next) {
                    case "RELEASED" -> command(db,store,no,"ReleaseBenefit");
                    case "REDEEMED" -> command(db,store,no,"RedeemBenefit");
                    default -> hold;
                };
                check(cmd.path("eventId").equals(p.path("commandId")) && hold.path("eventId").equals(p.path("holdCommandId"))
                        && next.equals(p.path("result").asText()) && p.path("lockVersion").isIntegralNumber()
                        && p.path("lockVersion").asLong()>=0 && e.path("aggregateVersion").asLong()>0);
                for (String k : List.of("benefitId","customerId","campaignId")) {
                    check(hold.path("payload").path(k).equals(p.path(k)));
                }
                if (!"EARLY_RELEASE".equals(p.path("reason").asText())) {
                    for (String k : List.of("amountCent","subtotalCent","discountCent")) {
                        check(hold.path("payload").path(k).equals(p.path(k)));
                    }
                } else {
                    check(next.equals("RELEASED") && p.path("lockVersion").asLong()==0);
                }
                one(db.update("""
                    INSERT INTO order_benefit_inbox(event_id,aggregate_id,event_type,command_id,digest,envelope,received_at)
                    VALUES(?,?,?,?,SHA2(?,256),?,UTC_TIMESTAMP(6))
                    """,id,no,type,p.path("commandId").asText(),e.toString(),e.toString()));
                if (Set.of("RELEASED","RELEASING").contains(before) && Set.of("HELD","REJECTED").contains(next)) {
                    return;
                }
                check(switch (next) {
                    case "RELEASED" -> before.equals("RELEASING");
                    case "REDEEMED" -> before.equals("REDEEMING");
                    default -> before.equals("HOLDING");
                });
                one(db.update("""
                    UPDATE trade_order SET benefit_state=?,benefit_review=false,version=version+1,updated_at=UTC_TIMESTAMP(6)
                    WHERE order_no=? AND benefit_state=?
                    """,next,no,before));
                converge(db,store,no,trace);
            });
        } catch (IllegalArgumentException | org.springframework.dao.DuplicateKeyException conflict) {
            MessageConflict.record(db,e.toString(),id,no,trace,"BENEFIT_RESULT_CONFLICT");
        }
    }
}
