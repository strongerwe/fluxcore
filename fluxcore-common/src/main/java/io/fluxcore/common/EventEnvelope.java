package io.fluxcore.common;

import java.time.Instant;

/**
 * 封装事件标识、聚合版本、契约版本及业务载荷。
 *
 * <p>类型：record；源文件：EventEnvelope.java</p>
 * <p>创建时间：2026-12-18 10:43:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public record EventEnvelope<T>(
        String eventId,
        String eventType,
        String aggregateId,
        long aggregateVersion,
        Instant occurredAt,
        String traceId,
        int schemaVersion,
        T payload) {

    public EventEnvelope {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
    }
}
