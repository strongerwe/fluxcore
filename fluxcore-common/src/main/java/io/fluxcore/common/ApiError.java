package io.fluxcore.common;

/**
 * 定义可安全返回给调用方的错误码与提示。
 *
 * <p>类型：enum；源文件：ApiError.java</p>
 * <p>创建时间：2026-12-18 10:43:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public enum ApiError {
    UNAUTHENTICATED("请重新登录"),
    ACCESS_DENIED("没有访问权限"),
    DEPENDENCY_UNAVAILABLE("依赖服务暂不可用"),
    INVALID_ARGUMENT("请求参数错误"),
    INTERNAL_ERROR("服务内部错误");

    private final String message;

    ApiError(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
