package io.fluxcore.common;

/**
 * 定义应用接口的响应结构并关联请求追踪标识。
 *
 * <p>类型：record；源文件：ApiResponse.java</p>
 * <p>创建时间：2026-12-18 10:43:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public record ApiResponse<T>(String code, String message, T data, String traceId) {

    public static <T> ApiResponse<T> success(T data, String traceId) {
        return new ApiResponse<>("OK", "成功", data, traceId);
    }

    public static ApiResponse<Void> failure(ApiError error, String traceId) {
        return new ApiResponse<>(error.name(), error.message(), null, traceId);
    }
}
