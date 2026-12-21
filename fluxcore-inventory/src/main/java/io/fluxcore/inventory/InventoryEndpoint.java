package io.fluxcore.inventory;

import io.fluxcore.common.*;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.transaction.TransactionException;

import java.util.Collections;

import static io.fluxcore.inventory.StockProblem.require;

/**
 * 统一库存资源端的原始路径检查、独立授权和错误响应。
 *
 * <p>类型：class；源文件：InventoryEndpoint.java</p>
 * <p>创建时间：2026-12-19 10:31:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
abstract class InventoryEndpoint {
    final InventoryAccess access;
    final StockService stock;
    InventoryEndpoint(InventoryAccess access, StockService stock) {
        this.access = access;
        this.stock = stock;
    }

    abstract Object dispatch(InventoryRoute route, HttpServletRequest request, InventoryAccess.Actor actor, String trace);

    ResponseEntity<?> handle(HttpServletRequest request, boolean mall) {
        var route = InventoryRoute.match(request.getRequestURI());
        if (route == null || route.mall() != mall) {
            return ResponseEntity.notFound().build();
        }
        String trace = (String) request.getAttribute(TraceId.KEY);
        var headers = Collections.list(request.getHeaders("Authorization"));
        var log = LoggerFactory.getLogger(getClass());
        try {
            if (!route.method.equals(request.getMethod())) {
                return ResponseEntity.status(405).header("Allow",route.method).header("Cache-Control","no-store")
                        .body(ApiResponse.failure(ApiError.INVALID_ARGUMENT,trace));
            }
            var actor = access.authorize(route,route.method,headers,trace);
            if (route.method.equals("GET")) {
                require(request.getContentLengthLong() <= 0 && request.getHeader("Transfer-Encoding") == null);
            }
            if (route != InventoryRoute.MOVEMENTS) {
                require(request.getQueryString() == null);
            }
            Object data = dispatch(route,request,actor,trace);
            log.info("traceId={} operation={} status=200",trace,route);
            return reply(200,ApiResponse.success(data,trace));
        } catch (OAuth2AuthenticationException e) {
            var failure = AdminFailure.from(e,!headers.isEmpty(),mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
            var result = ResponseEntity.status(failure.status()).header("Cache-Control","no-store");
            if (failure.challenge() != null) {
                result.header("WWW-Authenticate", failure.challenge());
            }
            return result.body(ApiResponse.failure(failure.error(),trace));
        } catch (StockProblem e) {
            return reply(e.status,new ApiResponse<>(e.getMessage(),"库存请求未完成",null,trace));
        } catch (DuplicateKeyException e) {
            return reply(409,new ApiResponse<>("STOCK_CONFLICT","库存已变更",null,trace));
        } catch (DataAccessException | TransactionException e) {
            log.warn("traceId={} operation={} failure={}",trace,route,e.getClass().getSimpleName());
            return reply(503,ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE,trace));
        } catch (RuntimeException e) {
            log.error("traceId={} operation={} failure={}",trace,route,e.getClass().getSimpleName());
            return reply(500,ApiResponse.failure(ApiError.INTERNAL_ERROR,trace));
        }
    }

    private ResponseEntity<?> reply(int status, ApiResponse<?> body) {
        return ResponseEntity.status(status).header("Cache-Control","no-store").body(body);
    }

    long id(String s) {
        require(s != null && s.matches("[1-9][0-9]{0,18}"));
        try { return Long.parseLong(s); }
        catch (NumberFormatException e) { throw new StockProblem(400,"INVALID_ARGUMENT"); }
    }
}
