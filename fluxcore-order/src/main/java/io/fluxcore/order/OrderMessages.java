package io.fluxcore.order;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

import static io.fluxcore.order.OrderStore.one;

/**
 * 按订单串行处理库存回执与超时，缺失版本暂挂且只凭库存证据关闭。
 *
 * <p>类型：class；源文件：OrderMessages.java</p>
 * <p>创建时间：2026-12-20 21:37:04</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Configuration(proxyBeanMethods = false)
@Profile("order-local")
class OrderMessages {
    private final JdbcTemplate db;
    private final OrderStore store;
    private final TradeFlow flow;
    private final TransactionTemplate tx;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(OrderMessages.class);

    OrderMessages(JdbcTemplate db, OrderStore store, TransactionTemplate tx, TradeFlow flow) {
        this.flow = flow;
        this.db = db;
        this.store = store;
        this.tx = tx;
    }

    record State(String status, long version, long stock, boolean expired, String benefit) {
    }

    private State lock(String no) {
        return db.queryForObject("""
                SELECT status,version,stock_version,deadline_at<=UTC_TIMESTAMP(6),%s
                FROM trade_order WHERE order_no=? FOR UPDATE
                """.formatted(store.benefitsInstalled() ? "benefit_state" : "'NONE'"), (r, n) -> new State(r.getString(1), r.getLong(2), r.getLong(3), r.getBoolean(4),r.getString(5)), no);
    }

    private static void require(boolean value) {
        if (!value) {
            throw new IllegalArgumentException("库存回执冲突");
        }
    }

    void accept(JsonNode event) {
        String no = event.path("aggregateId").asText(), id = event.path("eventId").asText();
        long version = event.path("aggregateVersion").asLong();
        var payload = event.path("payload");
        String state = payload.path("state").asText();
        require(UUID.fromString(id).toString().equals(id) && no.matches("FC[A-F0-9]{32}")
                && no.equals(payload.path("orderId").asText()) && event.path("schemaVersion").asInt() == 1
                && version >= 1 && version <= 2 && Set.of("RESERVED", "REJECTED", "RELEASED", "CONFIRMED").contains(state)
                && ("Inventory" + state.charAt(0) + state.substring(1).toLowerCase(Locale.ROOT)).equals(event.path("eventType").asText()));
        tx.executeWithoutResult(t -> {
            lock(no);
            var existing = db.queryForList("SELECT envelope FROM order_inbox WHERE order_no=? AND stock_version=?", String.class, no, version);
            if (!existing.isEmpty()) {
                require(store.decode(existing.getFirst(), JsonNode.class).equals(event));
                return;
            }
            var type = state.equals("CONFIRMED") ? "ConfirmInventory" : state.equals("RELEASED") ? "ReleaseInventory" : "ReserveInventory";
            var command = db.queryForObject("SELECT event_id FROM order_outbox WHERE order_no=? AND event_type=?", String.class, no, type);
            require(command.equals(payload.path("commandId").asText()));
            if (state.equals("CONFIRMED")) {
                require("OK".equals(payload.path("reason").asText()));
            }
            var lines = payload.path("lines");
            require(lines.isArray());
            if (state.equals("RELEASED") && version == 1) {
                require(lines.isEmpty() && "EARLY_RELEASE".equals(payload.path("reason").asText()));
            } else {
                require(version == (Set.of("CONFIRMED","RELEASED").contains(state) ? 2 : 1));
                var expected = db.queryForObject("SELECT envelope FROM order_outbox WHERE order_no=? AND event_type='ReserveInventory'", String.class, no);
                require(store.decode(expected, JsonNode.class).path("payload").path("lines").equals(lines));
            }
            one(db.update("INSERT INTO order_inbox VALUES(?,?,?,?,'WAIT_GAP',UTC_TIMESTAMP(6))", id, no, version, store.encode(event)));
            for (int i = 0; i < 2; i++) {
                State current = lock(no);
                var next = db.queryForList("SELECT envelope FROM order_inbox WHERE order_no=? AND stock_version=? AND status='WAIT_GAP'",
                        String.class, no, current.stock + 1);
                if (next.isEmpty()) {
                    break;
                }
                var message = store.decode(next.getFirst(), JsonNode.class);
                apply(no, current, message.path("payload").path("state").asText());
                one(db.update("UPDATE order_inbox SET status='APPLIED' WHERE event_id=? AND status='WAIT_GAP'", message.get("eventId").asText()));
            }
        });
    }

    private void apply(String no, State current, String result) {
        if (current.expired) {
            expire(no, current);
            current = lock(no);
        }
        if (result.equals("CONFIRMED")) {
            require(current.status.equals("PAID"));
            one(db.update("""
                    UPDATE trade_order SET stock_state='CONFIRMED',stock_version=2,stock_review=false,
                      version=version+1,updated_at=UTC_TIMESTAMP(6)
                    WHERE order_no=? AND version=? AND status='PAID' AND stock_state='RESERVED' AND stock_version=1
                    """,no,current.version));
            return;
        }
        boolean closing = current.status.equals("CLOSING");
        require(closing || current.status.equals("CREATING"));
        boolean reserved = result.equals("RESERVED");
        if (result.equals("RELEASED")) {
            require(closing);
        }
        if (!current.benefit.equals("NONE")) {
            one(db.update("""
                UPDATE trade_order SET stock_state=?,version=version+1,stock_version=stock_version+1,
                updated_at=UTC_TIMESTAMP(6),reserved_at=IF(?='RESERVED',UTC_TIMESTAMP(6),reserved_at)
                WHERE order_no=? AND version=? AND status=? AND stock_version=?
                """,result,result,no,current.version,current.status,current.stock));
            BenefitFlow.converge(db,store,no,UUID.randomUUID().toString());
            return;
        }
        String next = reserved ? (closing ? "CLOSING" : "PENDING_PAYMENT") : "CLOSED";
        one(db.update("""
                UPDATE trade_order SET status=?,stock_state=?,version=version+1,stock_version=stock_version+1,
                updated_at=UTC_TIMESTAMP(6),close_reason=IF(?='REJECTED',COALESCE(close_reason,'INSUFFICIENT'),close_reason),
                reserved_at=IF(?='RESERVED',UTC_TIMESTAMP(6),reserved_at),
                closed_at=IF(?='CLOSED',UTC_TIMESTAMP(6),NULL),
                deadline_at=IF(?='PENDING_PAYMENT',UTC_TIMESTAMP(6)+INTERVAL 15 MINUTE,NULL)
                WHERE order_no=? AND version=? AND status=? AND stock_version=?
                """, next, result, result, result, next, next, no, current.version, current.status, current.stock));
    }

    private void expire(String no, State s) {
        if (!s.expired || !Set.of("CREATING", "PENDING_PAYMENT").contains(s.status)) {
            return;
        }
        if (s.status.equals("PENDING_PAYMENT")) {
            flow.expire(no);
            return;
        }
        one(db.update("""
                UPDATE trade_order SET status='CLOSING',deadline_at=NULL,updated_at=UTC_TIMESTAMP(6),
                version=version+1,close_reason=? WHERE order_no=? AND version=? AND status=? AND deadline_at<=UTC_TIMESTAMP(6)
                """, "CREATE_TIMEOUT", no, s.version, s.status));
        String trace = UUID.randomUUID().toString();
        store.command(no, s.version + 1, trace, List.of());
        BenefitFlow.finish(db,store,no,s.version+1,trace,false);
    }

    @Scheduled(fixedDelay = 5000)
    void timeout() {
        for (String status : List.of("CREATING", "PENDING_PAYMENT")) {
            for (String no : db.queryForList("""
                    SELECT order_no FROM trade_order WHERE status=? AND deadline_at<=UTC_TIMESTAMP(6)
                    ORDER BY deadline_at,id LIMIT 50
                    """, String.class, status)) {
                tx.executeWithoutResult(t -> expire(no, lock(no)));
            }
        }
    }

    @Scheduled(fixedDelay = 60000)
    void inspect() {
        db.update("DELETE FROM order_preview WHERE expires_at<UTC_TIMESTAMP(6)-INTERVAL 24 HOUR ORDER BY expires_at LIMIT 100");
        var n = db.queryForObject("""
                SELECT (SELECT COUNT(*) FROM order_inbox WHERE status='WAIT_GAP' AND received_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND)
                + (SELECT COUNT(*) FROM trade_order WHERE status IN ('CLOSING','CREATING') AND updated_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND)
                + (SELECT COUNT(*) FROM order_outbox WHERE status='DEAD' OR (status='PENDING' AND created_at<UTC_TIMESTAMP(6)-INTERVAL 60 SECOND))
                """, Long.class);
        if (n > 0) {
            LOG.warn("订单待核对条目数={}", n);
        }
    }
}
