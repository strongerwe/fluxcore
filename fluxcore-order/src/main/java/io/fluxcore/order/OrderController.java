package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.*;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.annotation.*;

import static io.fluxcore.order.Checkout.*;

/**
 * 精确校验两端的订单请求并按主体提供试算、提交和查询。
 *
 * <p>类型：class；源文件：OrderController.java</p>
 * <p>创建时间：2026-12-20 21:35:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@RestController
@Profile("order-local")
class OrderController extends PrivateEndpoint {
    private final TradeFlow flow;
    private final boolean enabled;
    private final OrderStore store;
    private final Checkout remote;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(OrderController.class);

    private final OrderSearch search;
    private final FulfillmentService fulfillment;

    OrderController(OrderSearch search, ObjectMapper json, OrderStore store, Checkout remote, TradeFlow flow, org.springframework.core.env.Environment env,
                    @org.springframework.lang.Nullable FulfillmentService fulfillment) {
        super(json);
        this.fulfillment = fulfillment;
        this.search = search;
        this.store = store;
        this.remote = remote;
        this.flow = flow;
        enabled=env.matchesProfiles("payment-local");
    }

    record Conflict(String code, String message, Object data, String traceId, String relatedOrderNo) {
    }

    @RequestMapping({"/api/mall/search/orders", "/api/admin/search/orders", "/api/admin/search/orders/progress",
            "/api/mall/orders", "/api/mall/orders/**", "/api/mall/order-previews",
            "/api/mall/order-previews/**", "/api/admin/orders/**"})
    ResponseEntity<?> orders(HttpServletRequest req) {
        String path = req.getRequestURI(), trace = (String) req.getAttribute(TraceId.KEY);
        var route = OrderRoute.match(path);
        try {
            if (route == null || route.afterSales() || route.fulfillment() || route==OrderRoute.PAYMENT_RECORD || (!enabled && (route==OrderRoute.PAY || route==OrderRoute.CANCEL))) {
                throw new Failure(404, "NOT_FOUND");
            }
            if (!route.methods.contains(req.getMethod())) {
                throw new Failure(405, "INVALID_ARGUMENT");
            }
            var preview = route == OrderRoute.PREVIEW ? remote.previewIdentity(req, trace) : null;
            var actor = preview == null ? remote.authenticate(req, route.mall(), trace) : preview.actor();
            long owner = actor.id();
            Object data;
            int status = 200;
            if (route == OrderRoute.SEARCH || route == OrderRoute.STAFF_SEARCH || route == OrderRoute.PROGRESS) {
                check(req.getContentLengthLong() <= 0 && req.getHeader("Transfer-Encoding") == null);
                try {
                    if (route == OrderRoute.PROGRESS) {
                        check(req.getQueryString() == null);
                        data = search.progress();
                    } else {
                        data = search.search(req.getParameterMap(), route.mall() ? owner : null);
                    }
                } catch (IllegalArgumentException | java.time.DateTimeException invalidParams) {
                    throw new Failure(400, "INVALID_ARGUMENT");
                }
            } else if (route==OrderRoute.CANCEL || route==OrderRoute.PAY) {
                check(req.getQueryString()==null && req.getContentLengthLong()<=0 && req.getHeader("Transfer-Encoding")==null);
                String no=path.split("/")[4];
                status=flow.request(owner,no,route==OrderRoute.CANCEL,trace);
                data = fulfillment == null ? store.detail(owner,no) : fulfillment.detail(owner,no);
            } else if (route == OrderRoute.ORDERS && req.getMethod().equals("GET")) {
                var query = req.getQueryString();
                check(req.getContentLengthLong() <= 0 && req.getHeader("Transfer-Encoding") == null);
                if (fulfillment == null) {
                    check(query == null || query.matches("cursor=FC[A-F0-9]{32}"));
                    data = store.list(owner, query == null ? null : query.substring(7));
                } else {
                    data = FulfillmentEndpoint.list(fulfillment, req, owner);
                }
            } else {
                var body = route == OrderRoute.PREVIEW
                        ? timed(trace, "body", () -> input(req))
                        : input(req);
                switch (route) {
                    case PREVIEW -> {
                        var intent = intent(body);
                        store.unused(owner, intent.cartVersion());
                        var quote = remote.quote(preview, intent);
                        data = timed(trace, "persist", () -> store.preview(owner, quote));
                    }
                    case ORDERS -> {
                        var id = body.path("previewId").textValue();
                        check(body.size() == 1 && id != null && OrderRoute.match("/api/mall/order-previews/" + id + "/result") == OrderRoute.RESULT);
                        var accepted = store.submit(actor, id, remote);
                        status = accepted.created() ? 202 : 200;
                        data = accepted.receipt();
                    }
                    case RESULT -> {
                        data = store.find(owner, path.split("/")[4]);
                        if (data == null) {
                            throw new Failure(404, "NOT_FOUND");
                        }
                    }
                    default -> {
                        var no = path.substring(path.lastIndexOf('/') + 1);
                        if (route.mall()) {
                            data = fulfillment == null ? store.detail(owner,no) : fulfillment.detail(owner,no);
                        } else {
                            boolean found = false;
                            try {
                                data = store.detail(null, no);
                                found = true;
                            } finally {
                                LOG.info("employee={} order={} found={} trace={}", owner, no, found, trace);
                            }
                        }
                    }
                }
            }
            return reply(status, ApiResponse.success(data, trace));
        } catch (Problem e) {
            return reply(e.status, new ApiResponse<>(e.getMessage(), "参数错误", null, trace));
        } catch (Failure e) {
            return reply(e.status, e.related == null ? new ApiResponse<>(e.getMessage(), "请求未完成", null, trace) :
                    new Conflict(e.getMessage(), "该购物车版本已有订单", null, trace, e.related));
        } catch (OAuth2AuthenticationException e) {
            var f = AdminFailure.from(e, req.getHeader("Authorization") != null,
                    route.mall() ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
            var out = ResponseEntity.status(f.status()).header("Cache-Control", "no-store");
            if (f.challenge() != null) {
                out.header("WWW-Authenticate", f.challenge());
            }
            return out.body(ApiResponse.failure(f.error(), trace));
        } catch (RuntimeException e) {
            LOG.error("order operation={} trace={} failure={}", route, trace, e.getClass().getSimpleName());
            return reply(503, ApiResponse.failure(ApiError.DEPENDENCY_UNAVAILABLE, trace));
        }
    }

    private ResponseEntity<?> reply(int status, Object data) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").body(data);
    }

    static Intent intent(JsonNode b) {
        String source = b.path("source").textValue(), id = b.path("addressId").textValue(), version = b.path("addressVersion").textValue();
        String benefit = b.path("benefitId").textValue();
        check(!b.has("benefitId") || benefit != null && benefit.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"));
        int extra = benefit == null ? 0 : 1;
        number(id, false);
        number(version, true);
        if ("CART".equals(source)) {
            String cart = b.path("cartVersion").textValue();
            check(b.size() == 4 + extra);
            number(cart, true);
            return new Intent(source, id, version, cart, null, null, null, benefit);
        }
        String product = b.path("productId").textValue(), sku = b.path("skuId").textValue();
        number(product, false);
        number(sku, false);
        var q = b.path("quantity");
        check("DIRECT".equals(source) && b.size() == 6 + extra && q.isIntegralNumber() && q.canConvertToInt()
                && q.intValue() >= 1 && q.intValue() <= 99);
        return new Intent(source, id, version, null, product, sku, q.intValue(), benefit);
    }
}
