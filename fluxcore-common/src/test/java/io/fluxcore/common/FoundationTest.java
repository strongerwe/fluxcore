package io.fluxcore.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证公共响应、追踪标识与消息信封的序列化契约。
 *
 * <p>类型：class；源文件：FoundationTest.java</p>
 * <p>创建时间：2026-12-18 10:42:27</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class FoundationTest {
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void keepsAllResponseFieldsEvenWhenDataIsNull() throws Exception {
        var body = json.valueToTree(ApiResponse.failure(ApiError.INTERNAL_ERROR, "trace"));
        assertEquals(json.readTree("""
                {"code":"INTERNAL_ERROR","message":"服务内部错误","data":null,"traceId":"trace"}
                """), body);
        assertEquals("ok", ApiResponse.success("ok", "trace").data());
    }

    @Test
    void retainsLegalTraceIdsAndReplacesInvalidInput() {
        for (String value : new String[]{"a", "A-0_z", "x".repeat(64)}) {
            assertEquals(value, TraceId.resolve(value));
        }
        for (String value : new String[]{null, "", " ", "abc\n", "a,b", "x".repeat(65), "中文"}) {
            String id = TraceId.resolve(value);
            assertTrue(id.matches("[A-Za-z0-9_-]{1,64}"));
            assertNotEquals(id, TraceId.resolve(value));
        }
    }

    @Test
    void roundTripsAllEightFieldsWithIndependentVersions() throws Exception {
        var event = new EventEnvelope<>("evt", "Sample", "agg", 42L,
                Instant.parse("2026-12-18T01:00:00Z"), "trace", 2, Map.of("sample", 1));
        String body = json.writeValueAsString(event);
        assertEquals(8, json.readTree(body).size());
        assertTrue(body.contains("2026-12-18T01:00:00Z"));
        assertEquals(event, json.readValue(body, new TypeReference<EventEnvelope<Map<String,Integer>>>() {}));
    }

    @Test
    void rejectsMissingEventId() {
        var failure = assertThrows(JsonProcessingException.class, () -> json.readValue("""
                {"eventType":"Sample","aggregateId":"agg","aggregateVersion":42,
                 "occurredAt":"2026-12-18T01:00:00Z","traceId":"trace","schemaVersion":2,"payload":1}
                """, EventEnvelope.class));
        assertTrue(failure.getMessage().contains("eventId"));
    }
}
