package io.fluxcore.reliable;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.*;
import org.springframework.core.env.Environment;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

/**
 * 封装售后专用通道的收发、摘要校验与冲突留证。
 *
 * <p>类型：class；源文件：SaleEvents.java</p>
 * <p>创建时间：2026-12-30 14:42:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
public final class SaleEvents {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public SaleEvents(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public static byte[] hash(JsonNode value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static void one(int count) {
        if (count != 1) {
            throw new IllegalStateException("售后写入行数异常");
        }
    }

    public void send(String type, String sale, long version, String command, String trace, Object payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("发件必须与业务写入同事务");
        }
        String id = UUID.randomUUID().toString();
        String key = command == null ? id : command;
        ObjectNode event = json.createObjectNode().put("eventId", id).put("eventType", type)
                .put("commandId", key).put("schemaVersion", 1).put("aggregateId", sale)
                .put("aggregateVersion", version).put("traceId", trace).put("occurredAt", Instant.now().toString());
        event.set("payload", json.valueToTree(payload));
        one(db.update("""
                INSERT INTO after_sale_outbox(event_id,case_no,event_type,command_id,digest,trace_id,envelope,due_at,created_at)
                VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, id,sale,type,key,hash(event),trace,event.toString()));
    }

    public void conflict(JsonNode e, String reason) {
        db.update("""
                INSERT INTO after_sale_conflict(event_id,reason,digest,trace_id,created_at)
                VALUES(?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id
                """,e.path("eventId").asText(), reason,hash(e),e.path("traceId").asText());
        org.slf4j.LoggerFactory.getLogger(SaleEvents.class).warn("after-sale conflict={} trace={}",reason,e.path("traceId").asText());
    }

    public ReliableChannel channel(TransactionTemplate tx, Environment env, ReliableChannel.Lane lane,
                                   Set<String> types, Consumer<JsonNode> handler) throws Exception {
        return new ReliableChannel(db,tx,lane,env.getProperty("fluxcore.mq.prefix","fc"),
                env.getProperty("fluxcore.mq.port",Integer.class,9876),env.getRequiredProperty("fluxcore.mq.key"),
                env.getRequiredProperty("fluxcore.mq.secret"), bytes -> {
                    JsonNode event;
                    try {
                        event = json.readTree(bytes);
                    } catch (java.io.IOException error) {
                        throw new IllegalArgumentException(error);
                    }
                    tx.executeWithoutResult(t -> accept(event,types,handler));
                });
    }

    private void accept(JsonNode e, Set<String> types, Consumer<JsonNode> handler) {
        String id = e.path("eventId").asText(), type = e.path("eventType").asText();
        String sale = e.path("aggregateId").asText(), cmd = e.path("commandId").asText(), trace = e.path("traceId").asText();
        if (!UUID.fromString(id).toString().equals(id) || !UUID.fromString(cmd).toString().equals(cmd)
                || !sale.matches("AS[A-F0-9]{32}") || !trace.matches("[a-zA-Z0-9_.-]{1,64}")) {
            throw new IllegalArgumentException("非法消息标识");
        }
        if (!types.contains(type) || !e.path("schemaVersion").equals(json.valueToTree(1))
                || !e.path("aggregateVersion").isIntegralNumber() || !e.path("aggregateVersion").canConvertToLong()
                || e.path("aggregateVersion").asLong()<1 || !e.path("payload").isObject()
                || !e.path("payload").path("orderNo").asText().matches("FC[A-F0-9]{32}")) {
            conflict(e,"INVALID_ENVELOPE");
            return;
        }
        byte[] digest = hash(e);
        db.update("""
                INSERT INTO after_sale_inbox VALUES(?,?,?,?,?,'PROCESSING',?,UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE event_id=event_id
                """,id,sale,type,cmd,digest,trace);
        var row = db.queryForMap("SELECT digest,status FROM after_sale_inbox WHERE event_id=? FOR UPDATE",id);
        if (!Arrays.equals(digest,(byte[])row.get("digest"))) {
            conflict(e,"EVENT_CHANGED");
            return;
        }
        if ("PROCESSING".equals(row.get("status"))) {
            if ((type.equals("RefundPayment") || type.equals("RestockOrder"))
                    && !db.queryForList("SELECT event_id FROM after_sale_outbox WHERE case_no=? FOR UPDATE",sale).isEmpty()) {
                conflict(e,"COMMAND_CHANGED");
            } else {
                handler.accept(e);
            }
            one(db.update("UPDATE after_sale_inbox SET status='DONE' WHERE event_id=? AND status='PROCESSING'",id));
        }
    }
}
