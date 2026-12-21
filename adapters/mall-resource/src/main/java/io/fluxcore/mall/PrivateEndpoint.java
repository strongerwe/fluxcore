package io.fluxcore.mall;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.*;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.transaction.TransactionException;

import java.io.IOException;
import java.util.function.Supplier;

/**
 * 校验商城本人资源的版本化请求并统一返回不缓存的响应。
 *
 * <p>类型：class；源文件：PrivateEndpoint.java</p>
 * <p>创建时间：2026-12-20 21:09:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
public abstract class PrivateEndpoint {
    protected final ObjectMapper json;

    protected PrivateEndpoint(ObjectMapper json) { this.json = json; }

    public static final class Problem extends RuntimeException {
        public final int status;
        public Problem(int status, String code) {
            super(code);
            this.status = status;
        }
    }

    protected static void check(boolean valid) {
        if (!valid) {
            throw new Problem(400, "INVALID_ARGUMENT");
        }
    }

    protected static long number(String raw, boolean zero) {
        check(raw != null && raw.matches(zero ? "0|[1-9][0-9]{0,18}" : "[1-9][0-9]{0,18}"));
        try { return Long.parseLong(raw); }
        catch (NumberFormatException e) { throw new Problem(400, "INVALID_ARGUMENT"); }
    }

    protected JsonNode input(HttpServletRequest request) {
        var query = request.getQueryString();
        if ("DELETE".equals(request.getMethod())) {
            empty(request);
            check(query != null && query.matches("version=[0-9]{1,19}"));
            return json.createObjectNode().put("version", query.substring(8));
        }
        check(query == null);
        if ("GET".equals(request.getMethod())) {
            empty(request);
            return null;
        }
        check(request.getContentType() != null && request.getContentType().matches("(?i)application/json(;.*)?"));
        try {
            byte[] bytes = request.getInputStream().readNBytes(8193);
            check(bytes.length <= 8192);
            var body = json.readTree(bytes);
            check(body != null && body.isObject());
            return body;
        } catch (IOException e) {
            throw new Problem(400, "INVALID_ARGUMENT");
        }
    }

    private void empty(HttpServletRequest request) {
        check(request.getContentLengthLong() <= 0 && request.getHeader("Transfer-Encoding") == null);
    }

    protected ResponseEntity<?> handle(HttpServletRequest req, boolean cart, Supplier<Object> action) {
        String trace = (String) req.getAttribute(TraceId.KEY);
        var route = MallRoute.match(req.getRequestURI());
        try {
            if (route == null || route.cart != cart) {
                throw new Problem(404, "NOT_FOUND");
            }
            if (!route.methods.contains(req.getMethod())) {
                throw new Problem(405, "INVALID_ARGUMENT");
            }
            return reply(200, ApiResponse.success(action.get(), trace));
        } catch (Problem e) {
            return reply(e.status, new ApiResponse<>(e.getMessage(), "请求未完成", null, trace));
        } catch (OAuth2AuthenticationException e) {
            var f = AdminFailure.from(e, req.getHeader("Authorization") != null, AdminTokens.Domain.MALL);
            var response = ResponseEntity.status(f.status()).header("Cache-Control","no-store");
            if (f.challenge() != null) {
                response.header("WWW-Authenticate", f.challenge());
            }
            return response.body(ApiResponse.failure(f.error(), trace));
        } catch (DataAccessException | TransactionException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("traceId={} operation={} failure={}", trace, route, e.getClass().getSimpleName());
            return reply(503, ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE, trace));
        }
    }

    private ResponseEntity<?> reply(int status, Object body) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").body(body);
    }
}
