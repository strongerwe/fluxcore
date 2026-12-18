package io.fluxcore.mvc;

import io.fluxcore.common.TraceId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 为MVC请求绑定追踪标识并在处理结束后恢复线程上下文。
 *
 * <p>类型：class；源文件：MvcTraceFilter.java</p>
 * <p>创建时间：2026-12-18 10:45:18</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class MvcTraceFilter extends OncePerRequestFilter {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(MvcTraceFilter.class);

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = (String) request.getAttribute(TraceId.KEY);
        if (id == null) {
            id = TraceId.resolve(request.getHeader(TraceId.HEADER));
            request.setAttribute(TraceId.KEY, id);
        }
        response.setHeader(TraceId.HEADER, id);
        String previous = MDC.get(TraceId.KEY);
        MDC.put(TraceId.KEY, id);
        try {
            LOG.info("method={} traceId={}", request.getMethod(), id);
            chain.doFilter(request, response);
        } finally {
            if (previous == null) {
                MDC.remove(TraceId.KEY);
            } else {
                MDC.put(TraceId.KEY, previous);
            }
        }
    }
}
