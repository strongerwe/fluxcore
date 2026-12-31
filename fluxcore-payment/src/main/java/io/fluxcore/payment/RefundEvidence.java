package io.fluxcore.payment;

import io.fluxcore.reliable.SaleEvidence;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

/**
 * 按原支付与售后号核对退款证据。
 *
 * <p>类型：class；源文件：RefundEvidence.java</p>
 * <p>创建时间：2026-12-31 22:14:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@RestController
@Profile("after-sales-ops-local & after-sales-local & order-local & payment-local")
class RefundEvidence {
    private final JdbcTemplate db;
    private final String key;

    RefundEvidence(JdbcTemplate db, Environment env) {
        this.db = db;
        key = SaleEvidence.key(env.getProperty("fluxcore.after-sales.ops.payment-key"));
    }

    @GetMapping("/internal/after-sales/{sale}/evidence")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<?> evidence(HttpServletRequest req, @PathVariable String sale) {
        if (!SaleEvidence.authorized(key, Collections.list(req.getHeaders("Authorization")))) {
            return ResponseEntity.status(403).build();
        }
        String order = req.getHeader("X-Order-No");
        String payment = req.getHeader("X-Payment-No");
        if (!"GET".equals(req.getMethod()) || req.getQueryString()!=null || req.getContentLengthLong()>0
                || req.getHeader("Transfer-Encoding")!=null || !sale.matches("AS[A-F0-9]{32}")
                || !req.getRequestURI().equals("/internal/after-sales/" + sale + "/evidence")
                || order==null || !order.matches("FC[A-F0-9]{32}") || Collections.list(req.getHeaders("X-Order-No")).size()!=1
                || payment==null || !payment.matches("PM[A-F0-9]{32}") || Collections.list(req.getHeaders("X-Payment-No")).size()!=1) {
            return ResponseEntity.badRequest().build();
        }
        var facts = SaleEvidence.messages(db,sale);
        facts.put("orderNo",order);
        facts.put("source","payment");
        facts.put("original",db.queryForList("""
                SELECT l.amount_cent amountCent,l.payment_no paymentNo,l.currency,p.state FROM payment_ledger l JOIN payment_order p ON p.payment_no=l.payment_no
                WHERE p.state='SUCCEEDED' AND l.order_no=? AND p.order_no=l.order_no AND l.payment_no=?
                AND l.amount_cent=p.amount_cent AND l.currency=p.currency AND p.currency='CNY'
                """,order,payment));
        facts.put("ledger",db.queryForList("""
                SELECT case_no caseNo,order_no orderNo,refund_no refundNo,command_id commandId,
                payment_no paymentNo,amount_cent amountCent,currency FROM refund_ledger
                WHERE order_no=? OR case_no=? OR payment_no=?
                """,order,sale,payment));
        facts.put("status",((List<?>)facts.get("ledger")).isEmpty() ? "ABSENT" : "PRESENT");
        return ResponseEntity.ok().header("Cache-Control","no-store").body(facts);
    }
}
