package io.fluxcore.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.*;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/**
 * 校验实时员工权限并按订单号返回脱敏模拟支付记录。
 *
 * <p>类型：class；源文件：PaymentController.java</p>
 * <p>创建时间：2026-12-21 10:00:33</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@RestController
@Profile("payment-local")
class PaymentController {
    private final AdminTokens staff = new AdminTokens(AdminTokens.Domain.STAFF);
    private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper json;
    private final JdbcTemplate db;

    PaymentController(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    private boolean allowed(HttpServletRequest req, String trace) throws java.io.IOException, InterruptedException {
        var headers = Collections.list(req.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw AdminTokens.invalid();
        }
        String header = headers.getFirst();
        var jwt = staff.verify(header.substring(7), trace);
        AdminTokens.requireScope(jwt, AdminTokens.Domain.STAFF);
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18082/api/admin/me"))
                .header("Authorization", header).header("X-Trace-Id", trace).timeout(Duration.ofSeconds(2)).build();
        var r = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() == 401) {
            throw AdminTokens.invalid();
        }
        if (r.statusCode() == 403) {
            return false;
        }
        if (r.statusCode() != 200) {
            throw AdminTokens.unavailable();
        }
        var body = json.readTree(r.body());
        var data = body.path("data");
        if (!"OK".equals(body.path("code").asText()) || !jwt.getSubject().equals("staff:" + data.path("id").asText())) {
            throw AdminTokens.invalid();
        }
        var permissions = data.path("permissions").valueStream().map(n -> n.asText()).toList();
        return permissions.containsAll(List.of("order:read", "payment:read"));
    }

    @RequestMapping("/api/admin/payments/**")
    ResponseEntity<?> lookup(HttpServletRequest req) {
        String path = req.getRequestURI(), trace = (String) req.getAttribute(TraceId.KEY);
        try {
            if (OrderRoute.match(path) != OrderRoute.PAYMENT_RECORD) {
                return error(404, "NOT_FOUND", trace);
            }
            if (!"GET".equals(req.getMethod())) {
                return error(405, "INVALID_ARGUMENT", trace);
            }
            if (!allowed(req, trace)) {
                return error(403, "FORBIDDEN", trace);
            }
            if (req.getQueryString() != null || req.getContentLengthLong() > 0 || req.getHeader("Transfer-Encoding") != null) {
                return error(400, "INVALID_ARGUMENT", trace);
            }
            var rows = db.query("""
                    SELECT p.*,l.transaction_no FROM payment_order p LEFT JOIN payment_ledger l USING(payment_no)
                    WHERE p.order_no=?
                    """, (r, n) -> {
                var item = new LinkedHashMap<String, Object>();
                item.put("orderNo", r.getString("order_no"));
                item.put("paymentNo", r.getString("payment_no"));
                item.put("transactionNo", r.getString("transaction_no"));
                item.put("channel", "SIMULATED");
                item.put("currency", r.getString("currency"));
                item.put("state", r.getString("state"));
                item.put("amountCent", r.getLong("amount_cent"));
                item.put("closeRequested", r.getString("close_command_id") != null);
                for (String k : List.of("created", "updated", "paid")) {
                    var value = r.getTimestamp(k + "_at");
                    item.put(k + "At", value == null ? null : value.toInstant());
                }
                return item;
            }, path.substring(path.lastIndexOf('/') + 1));
            if (rows.isEmpty()) {
                return error(404, "PAYMENT_NOT_FOUND", trace);
            }
            return ResponseEntity.ok().header("Cache-Control", "no-store").body(ApiResponse.success(rows.getFirst(), trace));
        } catch (OAuth2AuthenticationException ex) {
            var f = AdminFailure.from(ex, req.getHeader("Authorization") != null, AdminTokens.Domain.STAFF);
            var out = ResponseEntity.status(f.status()).header("Cache-Control", "no-store");
            if (f.challenge() != null) {
                out.header("WWW-Authenticate", f.challenge());
            }
            return out.body(ApiResponse.failure(f.error(), trace));
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            org.slf4j.LoggerFactory.getLogger(PaymentController.class).error("查询失败 trace={} error={}", trace, ex.getClass().getSimpleName());
            return error(503, "UNAVAILABLE", trace);
        }
    }

    private ResponseEntity<?> error(int status, String code, String trace) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").body(new ApiResponse<>(code, "支付查询未完成", null, trace));
    }
}
