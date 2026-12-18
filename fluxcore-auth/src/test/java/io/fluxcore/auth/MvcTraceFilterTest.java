package io.fluxcore.auth;

import io.fluxcore.common.TraceId;
import io.fluxcore.mvc.MvcTraceFilter;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证请求抛出异常后线程追踪上下文得到恢复。
 *
 * <p>类型：class；源文件：MvcTraceFilterTest.java</p>
 * <p>创建时间：2026-12-18 10:46:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class MvcTraceFilterTest {
    @Test
    void restoresPreviousContextAfterFailure() {
        var filter = new MvcTraceFilter();
        var request = new MockHttpServletRequest();
        request.addHeader(TraceId.HEADER, "inner");
        try (var ignored = MDC.putCloseable(TraceId.KEY, "outer")) {
            assertThrows(IOException.class, () ->
                    filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                        assertEquals("inner", MDC.get(TraceId.KEY));
                        throw new IOException();
                    }));
            assertEquals("outer", MDC.get(TraceId.KEY));
        }
    }
}
