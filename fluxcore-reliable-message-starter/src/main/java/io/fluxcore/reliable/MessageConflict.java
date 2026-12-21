package io.fluxcore.reliable;

import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.LoggerFactory;

/**
 * 保存无法自动处理的交易事件摘要与核对标识。
 *
 * <p>类型：class；源文件：MessageConflict.java</p>
 * <p>创建时间：2026-12-21 09:58:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
public final class MessageConflict {
    private MessageConflict() {
    }

    public static void record(JdbcTemplate db, String body, String id, String order, String trace, String reason) {
        if (!id.matches("[A-Za-z0-9_-]{1,64}")) {
            id = "unknown";
        }
        if (!trace.matches("[A-Za-z0-9_-]{1,64}")) {
            trace = "unknown";
        }
        if (!order.matches("FC[A-F0-9]{32}")) {
            order = null;
        }
        db.update("""
                INSERT INTO trade_message_conflict(source_id,payload_digest,order_no,trace_id,reason,created_at)
                VALUES(?,SHA2(?,256),?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE reason=reason
                """, id, body, order, trace, reason);
        LoggerFactory.getLogger(MessageConflict.class).warn("交易消息冲突 reason={} order={} trace={}", reason, order, trace);
    }
}
