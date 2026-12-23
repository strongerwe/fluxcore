package io.fluxcore.order;

import io.fluxcore.reliable.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.util.*;
import java.time.*;

/**
 * 按已核实的身份检索订单，并核对索引中的可见版本。
 *
 * <p>类型：class；源文件：OrderSearch.java</p>
 * <p>创建时间：2026-12-23 14:10:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
@Component
@EnableScheduling
@Profile("order-local")
final class OrderSearch implements AutoCloseable {
    private final JdbcTemplate db;
    private final SearchHttp http;
    private final SearchPublisher sender;

    OrderSearch(JdbcTemplate db, TransactionTemplate tx, Environment env) throws Exception {
        this.db = db;
        http = env.getProperty("search.read",Boolean.class,false) ? new SearchHttp(
                env.getRequiredProperty("search.user"),env.getRequiredProperty("search.password")) : null;
        sender = env.getProperty("search.send",Boolean.class,false) ? new SearchPublisher(db,tx,
                "fc_order_search_v1",env.getRequiredProperty("search.key"),env.getRequiredProperty("search.secret")) : null;
    }

    @Scheduled(fixedDelay=500)
    void publish() {
        if (sender != null) {
            sender.publish();
        }
    }

    @Override
    public void close() {
        if (sender != null) {
            sender.close();
        }
    }

    Object search(Map<String,String[]> params, Long buyer) {
        var page = new SearchPage(params,"from","to","status");
        if (buyer != null) {
            page.filter("term","ownerId",buyer.toString());
        }
        String status = page.get("status","");
        if (!status.isEmpty()) {
            if (!Set.of("CREATING","PENDING_PAYMENT","CLOSING","CLOSED","PAID").contains(status)) {
                throw new IllegalArgumentException();
            }
            page.filter("term","status",status);
        }
        String no = page.keyword.toUpperCase(Locale.ROOT);
        boolean exact = no.matches("FC[A-F0-9]{32}");
        if (exact) {
            page.filter("term","orderNo",no);
        }
        if (!exact || params.containsKey("from") || params.containsKey("to")) {
            var end = Instant.parse(page.get("to", Instant.now().toString()));
            var start = Instant.parse(page.get("from",end.minus(Duration.ofDays(30)).toString()));
            if (!start.isBefore(end) || Duration.between(start,end).compareTo(Duration.ofDays(90))>0) {
                throw new IllegalArgumentException();
            }
            page.filter("range","createdAt",Map.of("gte",start.toString(),"lt",end.toString()));
        }
        return page.fetch(http,"fc_orders_read","orderNo",exact ? null : "names",
                List.of(Map.of("createdAt","desc"),Map.of("orderNo","asc")), ids -> {
            var items = new HashMap<String,Object>();
            Map<String,Object> args = new HashMap<>();
            args.put("ids",ids.keySet());
            args.put("buyer",buyer);
            new NamedParameterJdbcTemplate(db).query("""
                    SELECT t.order_no,t.status,t.amount_cent,t.created_at,
                       (SELECT MAX(id) FROM search_outbox WHERE entity_id=t.id) rev
                    FROM trade_order t WHERE t.order_no IN (:ids)
                    """ + (buyer == null ? "" : " AND t.customer_id=:buyer"),args,row -> {
                String key = row.getString("order_no");
                if (Objects.equals(ids.get(key),row.getLong("rev"))) {
                    items.put(key,Map.of("orderNo",key,"status",row.getString("status"),
                            "amountCent",row.getLong("amount_cent"), "createdAt",
                            row.getObject("created_at",LocalDateTime.class).toInstant(ZoneOffset.UTC).toString()));
                }
            });
            return items;
        });
    }

    Object progress() {
        if (http == null) {
            throw new IllegalStateException("Search disabled");
        }
        long deadline = System.nanoTime()+800_000_000L;
        Map<String,Long> versions = new HashMap<>();
        db.query("""
                SELECT t.order_no,(SELECT MAX(id) FROM search_outbox WHERE entity_id=t.id) rev
                FROM trade_order t ORDER BY t.id LIMIT 1001
                """, (org.springframework.jdbc.core.RowCallbackHandler) row -> {
            versions.put(row.getString(1), row.getLong(2));
        });
        if (versions.size()>1000) {
            throw new IllegalStateException("Progress limit");
        }
        int matched = 0;
        var keys = new ArrayList<>(versions.keySet());
        for (int i=0;i<keys.size();i+=200) {
            var query = Map.of("size",200,"_source",List.of("revision"),"query",
                    Map.of("ids",Map.of("values",keys.subList(i,Math.min(i+200,keys.size())))));
            var response = http.call("POST","fc_orders_read/_search",query,deadline);
            for (var hit : response.required("hits").required("hits")) {
                long version = hit.required("_source").required("revision").asLong();
                if (version>0 && Objects.equals(versions.get(hit.required("_id").asText()),version)) {
                    matched++;
                }
            }
        }
        return Map.of("total",versions.size(),"matched",matched,"checkedAt",Instant.now().toString());
    }
}
