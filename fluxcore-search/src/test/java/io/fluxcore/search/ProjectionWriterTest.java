package io.fluxcore.search;

import io.fluxcore.reliable.SearchPage;
import org.junit.jupiter.api.Test;
import java.util.Map;
import io.fluxcore.reliable.SearchHttp;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证快照白名单、下架标记以及分页查询边界。
 *
 * <p>类型：class；源文件：ProjectionWriterTest.java</p>
 * <p>创建时间：2026-12-23 14:12:04</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
class ProjectionWriterTest {
    @Test
    void tombstoneAndPrivacy() throws Exception {
        var writer = new ProjectionWriter(null,"product","fc_products_v1,fc_products_v2");
        String body = """
                {"eventId":"12345678-1234-1234-1234-123456789012","schemaVersion":1,"revision":9,
                "payload":{"id":"3","name":"耳机","brandId":"2","categoryId":"1","visible":0,"minPriceCent":100}}
                """;
        var doc = writer.document(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(doc.required("visible").booleanValue());
        assertEquals(9,doc.required("revision").longValue());
        assertThrows(IllegalArgumentException.class, () -> writer.document(body.replace("name","phone").getBytes()));
        assertThrows(IllegalArgumentException.class, () -> new ProjectionWriter(null,"order","fc_products_v1"));
    }

    @Test
    void rejectForgedScopeAndInvalidPaging() {
        for (var input : java.util.List.of(Map.of("ownerId",new String[]{"2"}), Map.of("size",new String[]{"21"}),
                Map.of("page",new String[]{"1","2"}), Map.of("q",new String[]{"x".repeat(65)}))) {
            assertThrows(IllegalArgumentException.class, () -> new SearchPage(input));
        }
    }

    @Test
    void retryPartialWriteAndRejectConflictingReplay() throws Exception {
        var http = mock(SearchHttp.class);
        var writer = new ProjectionWriter(http, "product", "fc_products_v1,fc_products_v2");
        byte[] bytes = """
                {"eventId":"12345678-1234-1234-1234-123456789012","schemaVersion":1,"revision":9,
                "payload":{"id":"3","name":"耳机","brandId":"2","categoryId":"1","visible":0,"minPriceCent":100}}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var ok = new ObjectMapper().createObjectNode();
        var stored = ok.deepCopy();
        stored.set("_source", writer.document(bytes));
        String path = "/_doc/3?version_type=external&version=9";
        when(http.call(eq("PUT"), eq("fc_products_v1" + path), any(), anyLong()))
                .thenReturn(ok).thenReturn(null);
        when(http.call(eq("PUT"), eq("fc_products_v2" + path), any(), anyLong()))
                .thenThrow(new IllegalStateException("offline")).thenReturn(ok);
        when(http.call(eq("GET"), eq("fc_products_v1/_doc/3"), isNull(), anyLong())).thenReturn(stored);
        assertThrows(IllegalStateException.class, () -> writer.accept(bytes));
        writer.accept(bytes);
        stored.set("_source", writer.document(bytes).put("visible", true));
        assertThrows(IllegalStateException.class, () -> writer.accept(bytes));
        stored.set("_source", writer.document(bytes).put("revision", 10));
        writer.accept(bytes);
        verify(http, times(3)).call(eq("PUT"), eq("fc_products_v2" + path), any(), anyLong());
    }
}
