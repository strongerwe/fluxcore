package io.fluxcore.user.api.admin;

import io.fluxcore.common.TraceId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.function.Supplier;

/**
 * 记录员工请求分段耗时并限制日志输出字段。
 *
 * <p>类型：class；源文件：StaffTiming.java</p>
 * <p>创建时间：2026-12-18 15:11:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class StaffTiming {
    private static final Logger LOG = LoggerFactory.getLogger(StaffTiming.class);

    private StaffTiming() {}

    static void finish(String trace, String stage, String result, long start) {
        if (trace != null) {
            LOG.info("traceId={} stage={} result={} elapsedMs={}", trace, stage, result,
                    (System.nanoTime() - start) / 1_000_000);
        }
    }

    static <T> T query(String stage, Supplier<T> action) {
        long start = System.nanoTime();
        boolean success = false;
        try {
            T value = action.get();
            success = true;
            return value;
        } finally {
            finish(MDC.get(TraceId.KEY), stage, success ? "ok" : "error", start);
        }
    }
}
