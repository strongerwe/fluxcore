package io.fluxcore.reliable;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.acl.common.*;
import org.apache.rocketmq.client.producer.*;
import org.apache.rocketmq.common.message.Message;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;

/**
 * 以租约认领本域搜索快照并发送到独立的 RocketMQ 主题。
 *
 * <p>类型：class；源文件：SearchPublisher.java</p>
 * <p>创建时间：2026-12-23 14:09:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
public final class SearchPublisher implements AutoCloseable {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SearchPublisher.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final DefaultMQProducer producer;
    private final ObjectMapper json = new ObjectMapper();
    private final String topic;

    public SearchPublisher(JdbcTemplate db, TransactionTemplate tx, String topic, String key, String secret) throws Exception {
        this.db = db;
        this.tx = tx;
        this.topic = topic;
        producer = new DefaultMQProducer(topic + "_p", new AclClientRPCHook(new SessionCredentials(key, secret)));
        producer.setNamesrvAddr("127.0.0.1:9876");
        MqClientIdentity.assign(producer, topic + "_publisher");
        producer.setRetryTimesWhenSendFailed(0);
        producer.start();
    }

    private record Row(long id, String event, String payload, int attempts) {}

    public void publish() {
        for (int i = 0; i < 100; i++) {
            String lease = UUID.randomUUID().toString();
            Row row = tx.execute(t -> {
                var rows = db.query("""
                        SELECT id,event_id,payload,attempts FROM search_outbox
                        WHERE status IN ('PENDING','SENDING') AND due_at<=UTC_TIMESTAMP(6)
                        ORDER BY due_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
                        """, (r,n) -> new Row(r.getLong(1), r.getString(2), r.getString(3), r.getInt(4)));
                if (rows.isEmpty()) {
                    return null;
                }
                var next = rows.getFirst();
                if (db.update("""
                        UPDATE search_outbox SET status='SENDING',attempts=attempts+1,lease_id=?,
                        due_at=UTC_TIMESTAMP(6)+INTERVAL 30 SECOND WHERE id=? AND status IN ('PENDING','SENDING')
                        """, lease, next.id) != 1) {
                    throw new IllegalStateException("Search lease");
                }
                return next;
            });
            if (row == null) {
                return;
            }
            String state = "DEAD";
            try {
                if (row.attempts < 5) {
                    byte[] bytes = json.writeValueAsBytes(Map.of("schemaVersion", 1, "eventId", row.event,
                            "traceId", row.event, "revision", row.id, "payload", json.readTree(row.payload)));
                    var result = producer.send(new Message(topic, "snapshot", row.event, bytes), 2000);
                    if (result.getSendStatus() != SendStatus.SEND_OK) {
                        throw new IllegalStateException("Search send");
                    }
                    state = "SENT";
                }
            } catch (Exception error) {
                if (error instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                state = row.attempts >= 4 ? "DEAD" : "PENDING";
                LOG.warn("search event={} result={} error={}", row.event, state, error.getClass().getSimpleName());
            }
            if (db.update("""
                    UPDATE search_outbox SET status=?,lease_id=NULL,due_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6))
                    WHERE id=? AND lease_id=? AND status='SENDING'
                    """, state, 1 << Math.min(row.attempts, 5), row.id, lease) != 1) {
                LOG.warn("search lease lost event={}", row.event);
            }
            if (!state.equals("SENT")) {
                return;
            }
        }
    }

    @Override
    public void close() {
        producer.shutdown();
    }
}
