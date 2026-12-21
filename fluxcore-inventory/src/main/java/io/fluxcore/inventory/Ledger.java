package io.fluxcore.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.inventory.StockMapper.Row;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.UUID;

/**
 * 在同一事务记录库存余额、变动流水和待投递事件。
 *
 * <p>类型：class；源文件：Ledger.java</p>
 * <p>创建时间：2026-12-19 10:28:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@Component
@Profile("inventory-local")
class Ledger {
    final StockMapper stocks;
    final JdbcTemplate db;
    private final ObjectMapper json;

    Ledger(StockMapper stocks, JdbcTemplate db, ObjectMapper json) {
        this.stocks = stocks;
        this.db = db;
        this.json = json;
    }

    String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    byte[] hash(Object value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(encode(value).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void one(int count) {
        if (count != 1) {
            throw new IllegalStateException("库存写入行数异常");
        }
    }

    String change(Row before, Row after, String kind, String actor, String reason, String source, String trace) {
        if (before == null) {
            one(stocks.create(after));
        } else {
            one(stocks.replace(after));
        }
        one(db.update("""
                INSERT INTO stock_movement(sku_id,version,kind,before_on_hand,before_reserved,
                after_on_hand,after_reserved,actor,reason,source_id,trace_id,created_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6))
                """, after.skuId(), after.version(), kind, before == null ? 0 : before.onHand(),
                before == null ? 0 : before.reserved(), after.onHand(), after.reserved(), actor, reason, source, trace));
        return db.queryForObject("SELECT LAST_INSERT_ID()", String.class);
    }

    String event(String type, String key, long version, String name, String trace, Object data) {
        var envelope = new EventEnvelope<>(UUID.randomUUID().toString(), name, key, version, Instant.now(), trace, 1, data);
        one(db.update("""
                INSERT INTO inventory_outbox VALUES(?,?,?,?,?,?,'PENDING',UTC_TIMESTAMP(6))
                """, envelope.eventId(), type, key, version, name, encode(envelope)));
        return envelope.eventId();
    }
}
