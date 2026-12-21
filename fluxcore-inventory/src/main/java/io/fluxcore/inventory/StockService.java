package io.fluxcore.inventory;

import io.fluxcore.inventory.StockMapper.Row;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static io.fluxcore.inventory.StockProblem.*;
import static io.fluxcore.inventory.Ledger.one;

/**
 * 处理运营建账、按版本调整、回执核查和库存流水查询。
 *
 * <p>类型：class；源文件：StockService.java</p>
 * <p>创建时间：2026-12-19 10:28:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@Service
@Profile("inventory-local")
class StockService {
    record Balance(String skuId, int onHand, int reserved, int available, String version) {
        Balance(Row r) {
            this(Long.toString(r.skuId()), r.onHand(), r.reserved(), r.available(), Long.toString(r.version()));
        }
    }
    record Receipt(UUID requestId, String movementId, Balance result) {}
    record Change(long productId, long skuId, UUID requestId, Long version, int amount, String reason) {
        Change {
            require(productId > 0 && skuId > 0 && requestId != null && reason != null);
            reason = reason.strip();
            require(!reason.isEmpty() && reason.codePointCount(0, reason.length()) <= 200
                    && reason.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE));
            require(Math.abs((long) amount) <= 999999999 && (version == null ? amount >= 0 : version > 0 && amount != 0));
        }
    }
    record Movement(String movementId, String kind, int beforeOnHand, int beforeReserved, Balance after,
                    String actor, String reason, String traceId, String createdAt) {}

    private final Ledger ledger;
    StockService(Ledger ledger) { this.ledger = ledger; }

    Balance balance(long sku) {
        Row row = ledger.stocks.find(sku);
        if (row == null) {
            throw new StockProblem(404, "STOCK_NOT_INITIALIZED");
        }
        return new Balance(row);
    }

    String availability(long sku, long product) {
        Row row = ledger.stocks.find(sku);
        if (row == null) {
            return "UNAVAILABLE";
        }
        if (row.productId() != product) {
            throw new StockProblem(404, "PRODUCT_NOT_FOUND");
        }
        return row.available() > 0 ? "IN_STOCK" : "SOLD_OUT";
    }

    Map<String, Object> movements(long sku, long before) {
        balance(sku);
        var rows = ledger.db.query("""
                SELECT * FROM stock_movement FORCE INDEX(ix_history)
                WHERE sku_id=? AND id<? ORDER BY id DESC LIMIT 21
                """, (r,n) -> new Movement(r.getString("id"), r.getString("kind"), r.getInt("before_on_hand"),
                r.getInt("before_reserved"), new Balance(new Row(sku, 0, r.getInt("after_on_hand"),
                r.getInt("after_reserved"), r.getLong("version"))), r.getString("actor"), r.getString("reason"),
                r.getString("trace_id"), r.getTimestamp("created_at").toInstant().toString()), sku, before);
        return Map.of("items", rows.stream().limit(20).toList(), "hasMore", rows.size() > 20);
    }

    Receipt receipt(long staff, UUID id) {
        var results = ledger.db.queryForList("""
                SELECT result FROM adjustment_receipt WHERE staff_id=? AND request_id=?
                """, String.class, staff, id.toString());
        if (results.isEmpty()) {
            throw new StockProblem(404, "RECEIPT_NOT_FOUND");
        }
        return ledger.decode(results.getFirst(), Receipt.class);
    }

    @Transactional
    public Receipt write(long staff, String trace, Change c, Runnable verifyProduct, Runnable recheck) {
        String id = c.requestId().toString();
        byte[] hash = ledger.hash(c);
        var db = ledger.db;
        db.update("""
                INSERT INTO adjustment_receipt VALUES(?,?,?,NULL,UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE staff_id=staff_id
                """, staff, id, hash);
        var prior = db.queryForObject("""
                SELECT request_hash,result FROM adjustment_receipt WHERE staff_id=? AND request_id=? FOR UPDATE
                """, (r,n) -> {
            if (!Arrays.equals(hash, r.getBytes(1))) {
                throw new StockProblem(409, "REQUEST_CONFLICT");
            }
            return r.getString(2);
        }, staff, id);
        if (prior != null) {
            return ledger.decode(prior, Receipt.class);
        }
        verifyProduct.run();
        Row old = ledger.stocks.lock(c.skuId());
        boolean init = c.version() == null;
        if (init ? old != null : old == null || old.productId() != c.productId() || old.version() != c.version()) {
            throw conflict();
        }
        long total = (init ? 0L : old.onHand()) + c.amount();
        int held = init ? 0 : old.reserved();
        if (total < held || total > 999999999) {
            throw conflict();
        }
        var row = new Row(c.skuId(), c.productId(), (int) total, held, init ? 1 : old.version()+1);
        String movement = ledger.change(old, row, init ? "INIT" : "ADJUST", "staff:"+staff, c.reason(), id, trace);
        var result = new Receipt(c.requestId(), movement, new Balance(row));
        ledger.event("SKU", Long.toString(c.skuId()), row.version(), init ? "StockInitialized" : "StockAdjusted",
                trace, Map.of("skuId", result.result().skuId(), "delta", c.amount()));
        one(db.update("UPDATE adjustment_receipt SET result=? WHERE staff_id=? AND request_id=? AND result IS NULL",
                ledger.encode(result), staff, id));
        recheck.run();
        return result;
    }
}
