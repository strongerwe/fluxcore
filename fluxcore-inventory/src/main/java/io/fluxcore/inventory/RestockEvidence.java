package io.fluxcore.inventory;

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
 * 按原订单和售后号提供逐规格扣减与回补证据。
 *
 * <p>类型：class；源文件：RestockEvidence.java</p>
 * <p>创建时间：2026-12-31 22:14:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@RestController
@Profile("after-sales-ops-local & after-sales-local & order-local & payment-local & inventory-local")
class RestockEvidence {
    private final JdbcTemplate db;
    private final String key;

    RestockEvidence(JdbcTemplate db, Environment env) {
        this.db = db;
        key = SaleEvidence.key(env.getProperty("fluxcore.after-sales.ops.inventory-key"));
    }

    @GetMapping("/internal/after-sales/{sale}/evidence")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<?> evidence(HttpServletRequest req, @PathVariable String sale) {
        if (!SaleEvidence.authorized(key, Collections.list(req.getHeaders("Authorization")))) {
            return ResponseEntity.status(403).build();
        }
        String order = req.getHeader("X-Order-No");

        if (!"GET".equals(req.getMethod()) || req.getQueryString()!=null || req.getContentLengthLong()>0
                || req.getHeader("Transfer-Encoding")!=null || !sale.matches("AS[A-F0-9]{32}")
                || !req.getRequestURI().equals("/internal/after-sales/" + sale + "/evidence")
                || order==null || !order.matches("FC[A-F0-9]{32}") || Collections.list(req.getHeaders("X-Order-No")).size()!=1
                || req.getHeader("X-Payment-No")!=null) {
            return ResponseEntity.badRequest().build();
        }
        var facts = SaleEvidence.messages(db,sale);
        facts.put("orderNo",order);
        facts.put("source","inventory");
        facts.put("original",db.queryForList("""
                SELECT CAST(l.sku_id AS CHAR) skuId,l.quantity FROM reservation_line l JOIN reservation r ON l.order_id=r.order_id
                WHERE l.order_id=? AND r.state='CONFIRMED' ORDER BY l.sku_id
                """,order));
        facts.put("ledger",db.queryForList("""
                SELECT case_no caseNo,order_no orderNo,refund_no refundNo,command_id commandId
                FROM after_sale_restock WHERE case_no=? OR order_no=?
                """,sale,order));
        facts.put("confirmed",db.queryForList("""
                SELECT CAST(sku_id AS CHAR) skuId,before_on_hand-after_on_hand quantity FROM stock_movement
                WHERE source_id=? AND kind='CONFIRM' ORDER BY sku_id
                """,order));
        facts.put("restocked",db.queryForList("""
                SELECT CAST(sku_id AS CHAR) skuId,after_on_hand-before_on_hand quantity FROM stock_movement
                WHERE source_id=? AND kind='RESTOCK' ORDER BY sku_id
                """,sale));
        facts.put("status",((List<?>)facts.get("ledger")).isEmpty() ? "ABSENT" : "PRESENT");
        return ResponseEntity.ok().header("Cache-Control","no-store").body(facts);
    }
}
