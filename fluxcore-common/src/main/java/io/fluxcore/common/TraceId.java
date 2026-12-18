package io.fluxcore.common;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 校验外部追踪标识并在缺失或非法时生成新标识。
 *
 * <p>类型：class；源文件：TraceId.java</p>
 * <p>创建时间：2026-12-18 10:43:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public final class TraceId {
    public static final String HEADER = "X-Trace-Id";
    public static final String KEY = "traceId";
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private TraceId() {
    }

    public static String resolve(String value) {
        return value != null && VALID.matcher(value).matches() ? value : UUID.randomUUID().toString();
    }
}
