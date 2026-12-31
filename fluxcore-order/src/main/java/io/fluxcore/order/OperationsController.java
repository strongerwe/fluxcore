package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.security.OrderRoute;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 校验售后运维只读权限并分页查询异常案件和处置回执。
 *
 * <p>类型：class；源文件：OperationsController.java</p>
 * <p>创建时间：2026-12-31 22:14:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@RestController
@Profile("after-sales-ops-local & after-sales-local & fulfillment-local & payment-local & order-local")
class OperationsController extends FulfillmentEndpoint {
    private final JdbcTemplate db;
    private final OperationsCheck checker;
    private static final String ROOT = "/api/admin/operations/after-sales/";
    private static final String RECEIPTS = """
            SELECT id,case_no caseNo,order_no orderNo,stage,reason,old_attempts oldAttempts,event_id eventId,
                   CONCAT('***',RIGHT(actor_id,1)) employee,accepted_at acceptedAt,'ACCEPTED' outcome
            FROM after_sale_recovery WHERE 1=1
            """;
    private static final String CASES = """
            SELECT a.id,a.case_no caseNo,a.order_no orderNo,a.state,a.updated_at updatedAt,
              IF(a.state='RESTOCKING' OR a.refund_at IS NOT NULL,'RESTOCK','REFUND') stage,
              CASE WHEN EXISTS(SELECT 1 FROM after_sale_outbox x WHERE x.case_no=a.case_no AND x.status='DEAD')
              THEN 'DEAD' WHEN a.state='REVIEW' THEN 'REVIEW'
              WHEN a.state IN ('REFUNDING','RESTOCKING') AND a.updated_at<=UTC_TIMESTAMP(6)-INTERVAL 120 SECOND
              THEN 'OVERDUE' END reason FROM after_sale a
            """;

    OperationsController(ObjectMapper json, Checkout auth, FulfillmentService service, JdbcTemplate db, OperationsCheck checker) {
        super(json,auth,service);
        this.db = db;
        this.checker = checker;
    }

    @GetMapping("/api/admin/operations/after-sales/**")
    ResponseEntity<?> read(HttpServletRequest req) {
        return dispatch(req,false);
    }

    @Override
    FulfillmentService.Result execute(HttpServletRequest req, OrderRoute route, String trace) {
        var actor = auth.localActor(req,false,trace);
        var me = auth.get(actor,18082,"admin/me");
        if (!Long.toString(actor.id()).equals(me.path("id").asText())
                || me.path("permissions").valueStream().noneMatch(p -> "after-sales-ops:read".equals(p.asText()))) {
            throw new Checkout.Failure(403,"FORBIDDEN");
        }
        check(req.getContentLengthLong()<=0 && req.getHeader("Transfer-Encoding")==null);
        var path = req.getRequestURI().substring(ROOT.length());
        if (path.startsWith("checks/")) {
            check(req.getQueryString()==null);
            var sale = path.substring(7);
            var facts = checker.inspect(sale);
            var records = db.queryForList(RECEIPTS+" AND case_no=? ORDER BY id DESC LIMIT 5",sale);
            records.forEach(OperationsController::expose);
            facts.put("records", records);
            return new FulfillmentService.Result(200,facts);
        }
        if (path.startsWith("recoveries/")) {
            check(req.getQueryString()==null);
            var rows = db.queryForList("""
                    SELECT request_id requestId,event_id eventId,accepted_at acceptedAt,trace_id traceId,'ACCEPTED' outcome
                    FROM after_sale_recovery WHERE actor_id=? AND request_id=?
                    """,actor.id(),path.substring(11));
            if (rows.isEmpty()) {
                throw new Checkout.Failure(404,"NOT_FOUND");
            }
            return new FulfillmentService.Result(200,rows.getFirst());
        }
        return new FulfillmentService.Result(200,page(req,path,actor.id()));
    }

    private static void expose(Map<String,Object> row) {
        row.remove("id");
        for (String column : List.of("acceptedAt","updatedAt")) {
            if (row.get(column) instanceof java.time.LocalDateTime time) {
                row.put(column,time.toInstant(java.time.ZoneOffset.UTC).toString());
            } else if (row.get(column) instanceof java.sql.Timestamp timestamp) {
                row.put(column,timestamp.toLocalDateTime().toInstant(java.time.ZoneOffset.UTC).toString());
            }
        }
    }

    private Object page(HttpServletRequest req,String path,long actor) {
        var fields = switch (path) {
            case "exceptions" -> Set.of("stage","reason","cursor");
            case "checks" -> Set.of("orderNo","caseNo","cursor");
            case "recoveries" -> Set.of("orderNo","caseNo","stage","cursor");
            default -> throw new Checkout.Failure(404,"NOT_FOUND");
        };
        String query = req.getQueryString();
        check(query==null || query.matches("[a-zA-Z]+=[a-zA-Z0-9_-]+(&[a-zA-Z]+=[a-zA-Z0-9_-]+)*"));
        var filters = new TreeMap<String,String>();
        req.getParameterMap().forEach((k,v) -> {
            check(fields.contains(k) && v.length==1);
            filters.put(k,v[0]);
        });
        String cursor = filters.remove("cursor");
        if (path.equals("checks")) {
            check(filters.size()==1);
        }
        String mark = UUID.nameUUIDFromBytes((actor+":"+path+filters).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        long before = Long.MAX_VALUE;
        if (cursor!=null) {
            check(cursor.matches(mark+"_[1-9][0-9]{0,17}"));
            before = Long.parseLong(cursor.substring(mark.length()+1));
        }
        var args = new ArrayList<Object>();
        boolean audit = path.equals("recoveries");
        String sql = audit ? RECEIPTS : "SELECT * FROM ("+CASES+") candidates WHERE 1=1";
        if (path.equals("exceptions")) {
            sql += " AND reason IS NOT NULL";
        }
        for (var entry : filters.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            check(switch (key) {
                case "stage" -> Set.of("REFUND","RESTOCK").contains(value);
                case "reason" -> Set.of("DEAD","REVIEW","OVERDUE").contains(value);
                case "orderNo" -> value.matches("FC[A-F0-9]{32}");
                case "caseNo" -> value.matches("AS[A-F0-9]{32}");
                default -> false;
            });
            String column = audit ? key.replace("No","_no") : key;
            sql += " AND "+column+"=?";
            args.add(value);
        }
        args.add(before);
        var rows = db.queryForList(sql+" AND id<? ORDER BY id DESC LIMIT 21",args.toArray());
        var result = new LinkedHashMap<String,Object>();
        result.put("nextCursor",rows.size()>20 ? mark+"_"+rows.get(19).get("id") : null);
        rows.forEach(OperationsController::expose);
        result.put("items",rows.subList(0,Math.min(rows.size(),20)));
        result.put("checkedAt",Instant.now().toString());
        return result;
    }
}
