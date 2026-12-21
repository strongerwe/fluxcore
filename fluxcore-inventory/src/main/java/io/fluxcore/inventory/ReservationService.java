package io.fluxcore.inventory;

import io.fluxcore.inventory.StockMapper.Row;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static io.fluxcore.inventory.Ledger.one;
import static io.fluxcore.inventory.StockProblem.require;

/**
 * 按订单串行裁决预占、确认和释放，原子记录去重结果与事件。
 *
 * <p>类型：class；源文件：ReservationService.java</p>
 * <p>创建时间：2026-12-19 10:28:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@Service
@Profile("inventory-local")
class ReservationService {
    enum Action { RESERVE, CONFIRM, RELEASE }
    record Line(long skuId, int quantity) {}
    record Command(UUID id, String order, Action action, List<Line> lines) {
        Command {
            require(id != null && order != null && order.matches("[A-Za-z0-9_-]{1,64}") && action != null);
            require(lines != null && lines.size() <= 100 && (action == Action.RESERVE) == !lines.isEmpty());
            require(lines.stream().allMatch(l -> l != null && l.skuId > 0 && l.quantity > 0 && l.quantity <= 999999999));
            lines = lines.stream().sorted(Comparator.comparingLong(Line::skuId)).toList();
            require(lines.stream().map(Line::skuId).distinct().count() == lines.size());
        }
    }
    record Outcome(String result, String state) {}
    private record Header(String state, long version, byte[] hash) {}

    private final Ledger ledger;
    ReservationService(Ledger ledger) { this.ledger = ledger; }

    @Transactional
    public Outcome execute(Command c, String trace) {
        return execute(c,trace,false);
    }

    @Transactional
    public Outcome execute(Command c,String trace,boolean publish) {
        var db = ledger.db;
        String id = c.id.toString();
        byte[] hash = ledger.hash(c);
        db.update("""
                INSERT INTO command_receipt VALUES(?,?,?,?,NULL,UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE command_id=command_id
                """, id,c.order,c.action.name(),hash);
        String prior = db.queryForObject("SELECT request_hash,result FROM command_receipt WHERE command_id=? FOR UPDATE",
                (r,n) -> {
                    if (!Arrays.equals(hash,r.getBytes(1))) {
                        alert(c,trace);
                        throw new StockProblem(409,"REQUEST_CONFLICT");
                    }
                    return r.getString(2);
                },id);
        if (prior != null) {
            return ledger.decode(prior,Outcome.class);
        }

        db.update("""
                INSERT INTO reservation VALUES(?,'NEW',0,UTC_TIMESTAMP(6),NULL,'')
                ON DUPLICATE KEY UPDATE order_id=order_id
                """, c.order);
        Header header = db.queryForObject("SELECT state,version,lines_hash FROM reservation WHERE order_id=? FOR UPDATE",
                (r,n) -> new Header(r.getString(1),r.getLong(2),r.getBytes(3)), c.order);
        Outcome result = transition(c,header,trace,publish);
        one(db.update("UPDATE command_receipt SET result=? WHERE command_id=? AND result IS NULL",
                ledger.encode(result),id));
        return result;
    }

    private Outcome transition(Command c, Header h, String trace,boolean publish) {
        boolean fresh = h.state.equals("NEW");
        if (fresh && c.action == Action.CONFIRM) {
            throw new StockProblem(409,"RESERVATION_NOT_READY");
        }
        if (!fresh && c.action == Action.RESERVE && Arrays.equals(h.hash,ledger.hash(c.lines))) {
            return new Outcome(h.state.equals("REJECTED") ? "REJECTED" : "RESERVED",h.state);
        }
        if (c.action == Action.RELEASE && Set.of("RELEASED","REJECTED").contains(h.state)
                || c.action == Action.CONFIRM && h.state.equals("CONFIRMED")) {
            return new Outcome(h.state,h.state);
        }
        if (!fresh && (!h.state.equals("RESERVED") || c.action == Action.RESERVE)) {
            alert(c,trace);
            return new Outcome("CONFLICT",h.state);
        }

        var db = ledger.db;
        List<Line> lines = fresh ? c.lines : db.query("""
                SELECT sku_id,quantity FROM reservation_line WHERE order_id=? ORDER BY sku_id
                """,(r,n) -> new Line(r.getLong(1),r.getInt(2)),c.order);
        if (!fresh && lines.isEmpty()) {
            throw new IllegalStateException("预占明细缺失");
        }
        // 固定顺序锁全单，全部检查通过后才写第一行余额。
        List<Row> rows = new ArrayList<>();
        boolean shortfall = false;
        for (Line line : lines) {
            if (fresh) {
                one(db.update("INSERT INTO reservation_line VALUES(?,?,?)",c.order,line.skuId,line.quantity));
            }
            Row row = ledger.stocks.lock(line.skuId);
            if (c.action == Action.RESERVE) {
                shortfall |= row == null || row.available() < line.quantity;
            } else if (row == null || row.reserved() < line.quantity) {
                throw new IllegalStateException("预占账差");
            }
            rows.add(row);
        }
        String next = switch (c.action) {
            case RESERVE -> shortfall ? "REJECTED" : "RESERVED";
            case CONFIRM -> "CONFIRMED";
            case RELEASE -> "RELEASED";
        };
        if (!shortfall) {
            for (int i=0; i<rows.size(); i++) {
                Row r = rows.get(i);
                int q = lines.get(i).quantity;
                Row after = new Row(r.skuId(),r.productId(),r.onHand() - (c.action == Action.CONFIRM ? q : 0),
                        r.reserved() + (c.action == Action.RESERVE ? q : -q),r.version()+1);
                ledger.change(r,after,c.action.name(),"system",next,c.order,trace);
            }
        }
        String reason = shortfall ? "INSUFFICIENT" : fresh && lines.isEmpty() ? "EARLY_RELEASE" : "OK";
        one(db.update("""
                UPDATE reservation SET state=?,version=version+1,updated_at=UTC_TIMESTAMP(6),lines_hash=?,reason=?
                WHERE order_id=? AND state=? AND version=?
                """,next,lines.isEmpty()?null:ledger.hash(lines),reason,c.order,h.state,h.version));
        String eventId=ledger.event("ORDER",c.order,h.version+1,"Inventory"+next.charAt(0)+next.substring(1).toLowerCase(Locale.ROOT),
                trace,Map.of("commandId",c.id,"orderId",c.order,"state",next,"reason",reason,"lines",lines));
        if(publish) {
            one(db.update("INSERT INTO inventory_delivery(event_id,due_at) VALUES(?,UTC_TIMESTAMP(6))",eventId));
        }
        return new Outcome(next,next);
    }

    private void alert(Command c,String trace) {
        LoggerFactory.getLogger(getClass()).warn("库存指令冲突 traceId={} order={} command={}",trace,c.order,c.id);
    }
}
