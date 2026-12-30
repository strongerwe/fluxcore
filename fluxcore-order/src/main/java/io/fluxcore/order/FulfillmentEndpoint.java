package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.*;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import java.util.Set;

/**
 * 校验履约请求的身份域、参数和错误响应。
 *
 * <p>类型：class；源文件：FulfillmentEndpoint.java</p>
 * <p>创建时间：2026-12-30 10:02:43</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
abstract class FulfillmentEndpoint extends PrivateEndpoint {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(FulfillmentEndpoint.class);
    final Checkout auth;
    final FulfillmentService service;

    FulfillmentEndpoint(ObjectMapper json, Checkout auth, FulfillmentService service) {
        super(json);
        this.auth = auth;
        this.service = service;
    }

    static Object list(FulfillmentService service, HttpServletRequest req, Long owner) {
        String key = owner == null ? "state" : "tab";
        String query = req.getQueryString();
        check(req.getContentLengthLong() <= 0 && req.getHeader("Transfer-Encoding") == null);
        check(query == null || query.matches("[a-z]+=[A-Z0-9_]+(&[a-z]+=[A-Z0-9_]+)?"));
        var params = req.getParameterMap();
        check(Set.of(key,"cursor").containsAll(params.keySet()));
        check(params.values().stream().allMatch(v -> v.length == 1));
        String tab = params.containsKey(key) ? req.getParameter(key) : owner == null ? "READY" : "ALL";
        return service.page(owner, tab, req.getParameter("cursor"));
    }

    abstract FulfillmentService.Result execute(HttpServletRequest req, OrderRoute route, String trace);

    ResponseEntity<?> dispatch(HttpServletRequest req, boolean mall) {
        String trace = (String) req.getAttribute(TraceId.KEY);
        var route = OrderRoute.match(req.getRequestURI());
        try {
            if (route == null || !(route.fulfillment() || route.afterSales()) || route.mall() != mall) {
                throw new Checkout.Failure(404,"NOT_FOUND");
            }
            if (!route.methods.contains(req.getMethod())) {
                throw new Checkout.Failure(405,"INVALID_ARGUMENT");
            }
            var result = execute(req, route, trace);
            return response(result.status(), ApiResponse.success(result.data(),trace));
        } catch (Problem e) {
            return response(e.status, new ApiResponse<>(e.getMessage(),"参数错误",null,trace));
        } catch (Checkout.Failure e) {
            LOG.warn("fulfillment action={} trace={} status={}", route,trace,e.status);
            return response(e.status,new ApiResponse<>(e.getMessage(),"履约请求未完成",null,trace));
        } catch (OAuth2AuthenticationException e) {
            var failure = AdminFailure.from(e,req.getHeader("Authorization") != null,
                    mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
            LOG.warn("fulfillment action={} trace={} status={}",route,trace,failure.status());
            var out = ResponseEntity.status(failure.status()).header("Cache-Control","no-store");
            if (failure.challenge() != null) {
                out.header("WWW-Authenticate",failure.challenge());
            }
            return out.body(ApiResponse.failure(failure.error(),trace));
        } catch (RuntimeException e) {
            LOG.error("fulfillment action={} trace={} failure={}",route,trace,e.getClass().getSimpleName());
            return response(503,ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE,trace));
        }
    }

    private ResponseEntity<?> response(int status, Object body) {
        return ResponseEntity.status(status).header("Cache-Control","no-store").body(body);
    }
}
