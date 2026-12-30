package io.fluxcore.order;

import io.fluxcore.order.Checkout.Actor;
import io.fluxcore.order.Checkout.Failure;
import io.fluxcore.order.FulfillmentMapper.Snapshot;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.time.Instant;
import java.util.*;

/**
 * 按权威订单事实裁决整单发货、签收及重复请求。
 *
 * <p>类型：class；源文件：FulfillmentService.java</p>
 * <p>创建时间：2026-12-30 10:01:07</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Service
@Profile("order-local & payment-local & fulfillment-local")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class FulfillmentService {
    record Shipment(String carrier, String trackingNo, Instant shippedAt, Instant receivedAt) {}
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    record AdminRow(String orderNo, String fulfillmentState, Instant paidAt, Instant shippedAt, Instant receivedAt, Boolean dispatchBlocked) {}
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    record MallRow(String orderNo, String fulfillmentState, String status, long amountCent, Instant createdAt,
                   String firstItemName, int totalQuantity,Boolean dispatchBlocked,String afterSalesState) {}
    record Page(List<?> items, String nextCursor) {}
    record Result(int status, Object data) {}
    record Parcel(String carrier, String trackingNo) {
        Parcel {
            trackingNo = trackingNo == null ? "" : trackingNo.strip();
            if (carrier == null || !Set.of("SF","ZTO","YTO","JD").contains(carrier)
                    || !trackingNo.matches("[a-zA-Z0-9][a-zA-Z0-9-]{4,38}[a-zA-Z0-9]")) {
                throw new Failure(400, "INVALID_ARGUMENT");
            }
            trackingNo = trackingNo.toUpperCase(Locale.ROOT);
        }
    }

    private boolean sales;
    private final FulfillmentMapper db;
    private final OrderStore orders;
    private final Checkout auth;

    FulfillmentService(FulfillmentMapper db, OrderStore orders, Checkout auth) {
        this.db = db;
        this.orders = orders;
        this.auth = auth;
    }

    @jakarta.annotation.PostConstruct
    void checkMigration() {
        sales = db.saleSchema()==1;
        if (db.checkSchema() != 9) {
            throw new IllegalStateException("启用履约前需核实订单库 V5 迁移");
        }
    }

    private Snapshot lookup(String no, Long owner, boolean lock) {
        var row = db.lookup(no, owner, lock, sales);
        if (row == null || (owner == null && row.state().equals("NONE"))) {
            throw new Failure(404, "NOT_FOUND");
        }
        return row;
    }

    public Page page(Long owner, String tab, String cursor) {
        var allowed = owner == null ? Set.of("READY","SHIPPED","RECEIVED","PROCESSING","REVIEW","ALL")
                : Set.of("READY","SHIPPED","RECEIVED","PENDING_PAYMENT","CLOSED","ALL");
        if (!allowed.contains(tab) || (cursor != null && !cursor.matches("FC[A-F0-9]{32}"))) {
            throw new Failure(400, "INVALID_ARGUMENT");
        }
        long before = cursor == null ? Long.MAX_VALUE : lookup(cursor, owner, false).id();
        var rows = db.pageRows(owner, tab, before, sales);
        var items = new ArrayList<Object>();
        for (var r : rows.stream().limit(20).toList()) {
            String state=r.saleState();
            Boolean blocked=sales ? state!=null && r.shippedAt()==null : null;
            if (owner == null) {
                items.add(new AdminRow(r.orderNo(), r.fulfillmentState(), r.paidAt(), r.shippedAt(), r.receivedAt(),blocked));
            } else {
                items.add(new MallRow(r.orderNo(), r.fulfillmentState(), r.status(), r.amountCent(), r.createdAt(),
                        r.firstItemName(), r.totalQuantity(),blocked,state));
            }
        }
        return new Page(items, rows.size() > 20 ? rows.get(19).orderNo() : null);
    }

    public Map<String,Object> detail(Long owner, String no) {
        var row = lookup(no, owner, false);
        var out = owner == null ? new LinkedHashMap<String,Object>() : orders.detail(owner, no);
        if (owner == null) {
            out.put("orderNo", no);
            out.put("paidAt", row.paidAt());
            out.put("lines", db.lines(row.id()));
        }
        out.put("fulfillmentState", row.state());
        if (sales) {
            String state=db.saleState(no);
            out.put("dispatchBlocked",state!=null && row.shippedAt()==null);
            if (owner!=null) {
                out.put("afterSalesState",state);
            }
        }
        out.put("shipment", row.shippedAt() == null ? null :
                new Shipment(row.carrier(),row.trackingNo(),row.shippedAt(),row.receivedAt()));
        var timeline = new ArrayList<Map<String,Object>>();
        if (row.shippedAt() != null) {
            timeline.add(event("SHIPPED", row.shippedAt(), owner));
        }
        if (row.receivedAt() != null) {
            timeline.add(event("RECEIVED", row.receivedAt(), owner));
        }
        out.put("timeline", timeline);
        return out;
    }

    private Map<String,Object> event(String action, Instant at, Long owner) {
        return owner == null ? Map.of("action",action,"at",at,"actorType",action.equals("SHIPPED") ? "STAFF" : "CUSTOMER")
                : Map.of("action",action,"at",at);
    }

    private Snapshot locked(Actor actor, String no, boolean buyer) {
        Long owner = buyer ? actor.id() : null;
        if (db.lockOrder(no, owner) == null) {
            throw new Failure(404, "NOT_FOUND");
        }
        var row = lookup(no, owner, true);
        if (buyer) {
            auth.verifyActor(actor, true);
        } else {
            auth.verifyFulfillment(actor, true);
        }
        return row;
    }

    @Transactional
    public Result ship(Actor actor, String no, Parcel parcel) {
        var row = locked(actor, no, false);
        if (row.shippedAt() != null) {
            if (!parcel.equals(new Parcel(row.carrier(),row.trackingNo()))) {
                throw new Failure(409, "STATE_CONFLICT");
            }
            return new Result(200, detail(null, no));
        }
        if (!row.state().equals("READY")) {
            throw new Failure(409, "STATE_CONFLICT");
        }
        try {
            requireOne(db.ship(row.id(),parcel.carrier(),parcel.trackingNo(),actor.id(),actor.trace()));
        } catch (DuplicateKeyException duplicate) {
            throw new Failure(409, "TRACKING_CONFLICT");
        }
        return new Result(201, detail(null, no));
    }

    @Transactional
    public Result receive(Actor actor, String no) {
        var row = locked(actor, no, true);
        if (row.receivedAt() == null) {
            if (!row.state().equals("SHIPPED")) {
                throw new Failure(409, "STATE_CONFLICT");
            }
            requireOne(db.receive(row.id(),actor.id(),actor.trace()));
        }
        return new Result(200, detail(actor.id(), no));
    }

    private void requireOne(int count) {
        if (count != 1) {
            throw new Failure(409, "STATE_CONFLICT");
        }
    }
}
