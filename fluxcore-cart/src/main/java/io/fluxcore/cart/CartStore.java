package io.fluxcore.cart;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * 在本人购物车头锁内执行版本校验和单款变更，空车保留历史版本。
 *
 * <p>类型：class；源文件：CartStore.java</p>
 * <p>创建时间：2026-12-20 21:12:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Repository
@Profile("cart-local")
class CartStore {
    record Item(long product, long sku, int quantity, boolean selected) {}
    record Snapshot(String version, List<Item> items) {}
    enum Action { ADD, REPLACE, REMOVE }

    private final JdbcTemplate db;
    CartStore(JdbcTemplate db) { this.db = db; }

    String version(long owner) {
        return db.queryForObject("SELECT COALESCE(MAX(version),0) FROM cart_header WHERE customer_id=?",String.class,owner);
    }

    Snapshot read(long owner) {
        return db.query("""
                SELECT h.version,i.product_id,i.sku_id,i.quantity,i.selected
                FROM cart_header h LEFT JOIN cart_item i ON i.customer_id=h.customer_id
                WHERE h.customer_id=? ORDER BY i.updated_at DESC,i.sku_id
                """, rs -> {
            String version = "0";
            var rows = new ArrayList<Item>();
            while (rs.next()) {
                version = rs.getString(1);
                if (rs.getObject(2) != null) {
                    rows.add(new Item(rs.getLong(2),rs.getLong(3),rs.getInt(4),rs.getBoolean(5)));
                }
            }
            return new Snapshot(version, rows);
        }, owner);
    }

    long product(long owner, long sku) {
        var ids = db.queryForList("SELECT product_id FROM cart_item WHERE customer_id=? AND sku_id=?",Long.class,owner,sku);
        if (ids.isEmpty()) {
            throw new Problem(404,"NOT_FOUND");
        }
        return ids.getFirst();
    }

    @Transactional(timeout=4)
    public Map<String,String> change(long owner, long expected, Action action, Item change) {
        db.update("INSERT INTO cart_header(customer_id) VALUES(?) ON DUPLICATE KEY UPDATE version=version",owner);
        long version = db.queryForObject("SELECT version FROM cart_header WHERE customer_id=? FOR UPDATE",Long.class,owner);
        if (expected != version) {
            throw new Problem(409,"VERSION_CONFLICT");
        }
        var rows = read(owner).items();
        var old = rows.stream().filter(r -> r.sku == change.sku).findFirst().orElse(null);
        if (action != Action.ADD && old == null) {
            throw new Problem(404,"NOT_FOUND");
        }
        if (action == Action.REMOVE) {
            if (db.update("DELETE FROM cart_item WHERE customer_id=? AND sku_id=?",owner,change.sku) != 1) {
                throw new Problem(409,"VERSION_CONFLICT");
            }
        } else if (old == null) {
            if (rows.size() >= 20) {
                throw new Problem(409,"LIMIT_EXCEEDED");
            }
            db.update("""
                    INSERT INTO cart_item(customer_id,sku_id,product_id,quantity,selected,created_at,updated_at)
                    VALUES(?,?,?,?,TRUE,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                    """,owner,change.sku,change.product,change.quantity);
        } else {
            if (old.product != change.product) {
                throw new Problem(409,"ITEM_UNAVAILABLE");
            }
            int quantity = action == Action.ADD ? old.quantity + change.quantity : change.quantity;
            if (quantity > 99) {
                throw new Problem(409,"LIMIT_EXCEEDED");
            }
            db.update("""
                    UPDATE cart_item SET quantity=?,selected=?,updated_at=UTC_TIMESTAMP(3)
                    WHERE customer_id=? AND sku_id=?
                    """,quantity,action == Action.ADD ? old.selected : change.selected,owner,change.sku);
        }
        if (db.update("UPDATE cart_header SET version=version+1 WHERE customer_id=? AND version=?",owner,version)!=1) {
            throw new Problem(409,"VERSION_CONFLICT");
        }
        return Map.of("version",Long.toString(version+1));
    }
}
