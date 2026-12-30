package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.EventEnvelope;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

import static io.fluxcore.order.Checkout.*;

/**
 * 保存交易快照并以本人确认号和购物车版本裁决重复提交。
 *
 * <p>类型：class；源文件：OrderStore.java</p>
 * <p>创建时间：2026-12-20 21:35:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Repository
@Profile("order-local")
class OrderStore {
    record Receipt(String orderNo, String status) {
    }

    record Accepted(boolean created, Receipt receipt) {
    }

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    OrderStore(JdbcTemplate db, ObjectMapper json, TransactionTemplate tx) {
        this.db = db;
        this.json = json;
        this.tx = tx;
    }

    // 允许兼容读端先于 V3 部署。迁移完成后重启服务刷新元数据。
    private volatile Boolean benefitSchema;

    boolean benefitsInstalled() {
        if (benefitSchema == null) {
            benefitSchema = db.queryForObject("""
                SELECT COUNT(*)=3 FROM information_schema.columns WHERE table_schema=DATABASE()
                AND table_name='trade_order' AND column_name IN ('promotion','benefit_state','benefit_review')
                """, Boolean.class);
        }
        return Boolean.TRUE.equals(benefitSchema);
    }

    String encode(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("编码失败", e);
        }
    }

    <T> T decode(String s, Class<T> type) {
        try {
            return json.readValue(s, type);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("快照不可用");
        }
    }

    static void one(int rows) {
        if (rows != 1) {
            throw new IllegalStateException("并发状态冲突");
        }
    }

    void unused(long owner, String cart) {
        if (cart == null) {
            return;
        }
        var existing = db.queryForList("SELECT order_no FROM trade_order WHERE customer_id=? AND cart_version=?",
                String.class, owner, cart);
        if (!existing.isEmpty()) {
            throw new Failure(409, "CART_ALREADY_ORDERED", existing.getFirst());
        }
    }

    Object preview(long owner, Quote q) {
        if (q.promotion()!=null && !benefitsInstalled()) {
            throw new Failure(503,"MARKETING_UNAVAILABLE");
        }
        var in = q.intent();
        unused(owner, in.cartVersion());
        String id = UUID.randomUUID().toString();
        one(db.update("""
                INSERT INTO order_preview(preview_id,customer_id,source,cart_version,address_id,address_version,
                  snapshot,created_at,expires_at) VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE)
                """, id, owner, in.source(), in.cartVersion(), in.addressId(), in.addressVersion(), encode(q)));
        var promo = q.promotion();
        if (promo != null) {
            db.update("UPDATE order_preview SET expires_at=LEAST(expires_at,?) WHERE preview_id=?",
                    java.sql.Timestamp.from(promo.expiresAt()),id);
        }
        var expires = db.queryForObject("SELECT expires_at FROM order_preview WHERE preview_id=?", java.sql.Timestamp.class, id);
        var result = new LinkedHashMap<String,Object>(Map.of("previewId", id, "expiresAt", expires.toInstant(), "source", in.source(), "shipping", q.shipping(),
                "lines", q.lines(), "subtotalCent", q.amountCent(), "freightCent", 0, "discountCent", 0, "amountCent", q.amountCent()));
        if (promo != null) {
            result.put("subtotalCent",promo.subtotalCent());
            result.put("discountCent",promo.discountCent());
            result.put("promotion",Map.of("benefitId",promo.benefitId(),"title",promo.title(),"kind",promo.kind(),"expiresAt",promo.expiresAt()));
        }
        return result;
    }

    Receipt find(long owner, String id) {
        return db.query("SELECT order_no,status FROM trade_order WHERE customer_id=? AND preview_id=?",
                (rs, n) -> new Receipt(rs.getString(1), rs.getString(2)), owner, id).stream().findFirst().orElse(null);
    }

    Quote original(long owner, String id, boolean lock) {
        return db.query("""
                SELECT snapshot,expires_at<=UTC_TIMESTAMP(6) FROM order_preview
                WHERE customer_id=? AND preview_id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs, n) -> {
            if (rs.getBoolean(2)) {
                throw new Failure(409, "PREVIEW_EXPIRED");
            }
            return decode(rs.getString(1), Quote.class);
        }, owner, id).stream().findFirst().orElseThrow(() -> new Failure(404, "NOT_FOUND"));
    }

    Accepted submit(Actor a, String id, Checkout remote) {
        long owner = a.id();
        var prior = find(owner, id);
        if (prior != null) {
            return new Accepted(false, prior);
        }
        try {
            var old = original(owner, id, false);
            unused(owner, old.intent().cartVersion());
            var fresh = remote.quote(a, old.intent());
            if (!fresh.equals(old)) {
                throw new Failure(409,old.promotion() == null ? "ITEM_CHANGED" : "PRICE_CHANGED");
            }
            remote.verifyActor(a, true);
            try {
                return tx.execute(status -> create(a, id, fresh));
            } catch (DuplicateKeyException conflict) {
                var saved = find(owner, id);
                if (saved != null) {
                    return new Accepted(false, saved);
                }
                unused(owner, old.intent().cartVersion());
                throw conflict;
            }
        } catch (Failure | org.springframework.security.oauth2.core.OAuth2AuthenticationException failure) {
            if (failure instanceof org.springframework.security.oauth2.core.OAuth2AuthenticationException auth
                    && io.fluxcore.security.AdminFailure.from(auth, true, io.fluxcore.security.AdminTokens.Domain.MALL).status() != 503) {
                throw failure;
            }
            var saved = find(owner, id);
            if (saved != null) {
                return new Accepted(false, saved);
            }
            throw failure;
        }
    }

    private Accepted create(Actor a, String id, Quote quote) {
        long owner = a.id();
        if (!original(owner, id, true).equals(quote)) {
            throw new Failure(409, "ITEM_CHANGED");
        }
        var saved = find(owner, id);
        if (saved != null) {
            return new Accepted(false, saved);
        }
        String no = "FC" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        one(db.update("""
                INSERT INTO trade_order(order_no,preview_id,customer_id,source,cart_version,shipping,amount_cent,
                   status,created_at,updated_at,deadline_at)
                VALUES(?,?,?,?,?,?,?,'CREATING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 60 SECOND)
                """, no, id, owner, quote.intent().source(), quote.intent().cartVersion(), encode(quote.shipping()), quote.amountCent()));
        long key = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (var l : quote.lines()) {
            one(db.update("INSERT INTO order_line VALUES(?,?,?,?,?,?,?,?)",
                    key, l.productId(), l.skuId(), l.name(), encode(l.specs()), l.unitPriceCent(), l.quantity(), l.lineCent()));
        }
        command(no, 1, a.trace(), quote.lines());
        if (quote.promotion() != null) {
            BenefitFlow.hold(db,this,no,owner,quote,a.trace());
        }
        if (db.update("""
                UPDATE order_preview SET order_no=? WHERE preview_id=? AND customer_id=? AND order_no IS NULL
                AND expires_at>UTC_TIMESTAMP(6)
                """, no, id, owner) != 1) {
            throw new Failure(409, "PREVIEW_EXPIRED");
        }
        return new Accepted(true, new Receipt(no, "CREATING"));
    }

    void command(String no, long version, String trace, List<Line> lines) {
        var id = UUID.randomUUID().toString();
        String type = lines.isEmpty() ? "ReleaseInventory" : "ReserveInventory";
        var items = lines.stream().map(l -> Map.of("skuId", Long.parseLong(l.skuId()), "quantity", l.quantity())).toList();
        var envelope = new EventEnvelope<>(id, type, no, version, Instant.now(), trace, 1,
                Map.of("orderId", no, "commandId", id, "lines", items));
        one(db.update("""
                INSERT INTO order_outbox(event_id,order_no,event_type,envelope,created_at,due_at)
                VALUES(?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, id, no, type, encode(envelope)));
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Object list(long owner, String cursor) {
        long before = Long.MAX_VALUE;
        if (cursor != null) {
            before = db.queryForList("SELECT id FROM trade_order WHERE customer_id=? AND order_no=?",
                    Long.class, owner, cursor).stream().findFirst().orElseThrow(() -> new Failure(404, "NOT_FOUND"));
        }
        var items = db.query("""
                SELECT order_no,status,amount_cent,created_at,
                  (SELECT name FROM order_line WHERE order_id=o.id ORDER BY sku_id LIMIT 1),
                  (SELECT SUM(quantity) FROM order_line WHERE order_id=o.id)
                FROM trade_order o FORCE INDEX (ix_owner) WHERE customer_id=? AND id<? ORDER BY id DESC LIMIT 21
                """, (rs, n) -> Map.of("orderNo", rs.getString(1), "status", rs.getString(2), "amountCent", rs.getLong(3),
                "createdAt", rs.getTimestamp(4).toInstant(), "firstItemName", rs.getString(5), "totalQuantity", rs.getInt(6)), owner, before);
        var page = new LinkedHashMap<String, Object>();
        page.put("nextCursor", items.size() > 20 ? items.get(19).get("orderNo") : null);
        page.put("items", items.stream().limit(20).toList());
        return page;
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Map<String,Object> detail(Long owner, String no) {
        var rows = db.query("SELECT * FROM trade_order WHERE order_no=?" + (owner == null ? "" : " AND customer_id=?"),
                (rs, n) -> {
                    var out = new LinkedHashMap<String, Object>();
                    out.put("orderNo", no);
                    out.put("source", rs.getString("source"));
                    out.put("status", rs.getString("status"));
                    out.put("stockState", rs.getString("stock_state"));
                    out.put("paymentState", rs.getString("payment_state"));
                    if (benefitsInstalled() && rs.getString("promotion") != null) {
                        var p = decode(rs.getString("promotion"),Promotion.class);
                        out.put("promotion",Map.of("kind",p.kind(),"title",p.title(),"subtotalCent",p.subtotalCent(),
                                "discountCent",p.discountCent(),"state",rs.getString("benefit_state"),"review",rs.getBoolean("benefit_review"),
                                owner == null ? "campaignId" : "benefitId",owner == null ? p.campaignId() : p.benefitId()));
                    }
                    out.put("stockReview", rs.getBoolean("stock_review"));
                    out.put("closeReason", rs.getString("close_reason"));
                    out.put("amountCent", rs.getLong("amount_cent"));
                    for (var key : List.of("created", "updated", "reserved", "deadline", "closed", "paid")) {
                        var value = rs.getTimestamp(key + "_at");
                        out.put(key + "At", value == null ? null : value.toInstant());
                    }
                    if (owner != null) {
                        out.put("shipping", decode(rs.getString("shipping"), Shipping.class));
                    }
                    out.put("lines", db.query("SELECT * FROM order_line WHERE order_id=? ORDER BY sku_id",
                            (r, k) -> Map.of("productId", r.getString("product_id"), "skuId", r.getString("sku_id"),
                                    "quantity", r.getInt("quantity"), "name", r.getString("name"), "specs", decode(r.getString("specs"), Map.class),
                                    "unitPriceCent", r.getInt("unit_price_cent"), "lineCent", r.getLong("line_cent")), rs.getLong("id")));
                    return out;
                }, owner == null ? new Object[]{no} : new Object[]{no, owner});
        return rows.stream().findFirst().orElseThrow(() -> new Failure(404, "NOT_FOUND"));
    }
}
