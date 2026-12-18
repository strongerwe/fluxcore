package io.fluxcore.web;

import io.fluxcore.common.ApiError;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 将控制器参数错误和内部异常映射为脱敏响应并保留框架状态语义。
 *
 * <p>类型：class；源文件：ApiExceptionHandler.java</p>
 * <p>创建时间：2026-12-18 10:45:18</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@RestControllerAdvice(annotations = RestController.class)
public final class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handle(Exception exception,
            @RequestAttribute(TraceId.KEY) String traceId) throws Exception {
        if (exception instanceof TypeMismatchException || exception instanceof HttpMessageNotReadableException
                || exception instanceof ErrorResponse error && error.getStatusCode().value() == 400) {
            return ResponseEntity.badRequest().body(ApiResponse.failure(ApiError.INVALID_ARGUMENT, traceId));
        }
        if (exception instanceof ErrorResponse error && error.getStatusCode().value() != 500) {
            throw exception;
        }
        LOG.error("traceId={} exception={}", traceId, exception.getClass().getName());
        return ResponseEntity.internalServerError().body(ApiResponse.failure(ApiError.INTERNAL_ERROR, traceId));
    }
}
