package io.fluxcore.product.catalog;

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
 * 检索公开商品候选并从本域复核上架状态、版本和有效价格。
 *
 * <p>类型：class；源文件：ProductSearch.java</p>
 * <p>创建时间：2026-12-23 14:10:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
@Component
@EnableScheduling
@Profile("product-local")
final class ProductSearch implements AutoCloseable {
    private final JdbcTemplate db;
    private final SearchHttp http;
    private final SearchPublisher sender;

    ProductSearch(JdbcTemplate db, TransactionTemplate tx, Environment env) throws Exception {
        this.db = db;
        http = env.getProperty("search.read",Boolean.class,false) ? new SearchHttp(
                env.getRequiredProperty("search.user"),env.getRequiredProperty("search.password")) : null;
        sender = env.getProperty("search.send",Boolean.class,false) ? new SearchPublisher(db,tx,
                "fc_product_search_v1",env.getRequiredProperty("search.key"),env.getRequiredProperty("search.secret")) : null;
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

    Object search(Map<String,String[]> params) {
        var page = new SearchPage(params,"categoryId","brandId","sort");
        for (String field : List.of("brandId","categoryId")) {
            if (params.containsKey(field)) {
                String id = page.get(field,"");
                if (!id.matches("[1-9][0-9]{0,18}") || Long.parseLong(id)<=0) {
                    throw new IllegalArgumentException();
                }
                page.filter("term",field,id);
            }
        }
        page.filter("term","visible",true);
        String sort = page.get("sort","relevance");
        var first = switch (sort) {
            case "priceAsc" -> Map.of("minPriceCent","asc");
            case "priceDesc" -> Map.of("minPriceCent","desc");
            case "relevance" -> Map.of("_score","desc");
            default -> throw new IllegalArgumentException();
        };
        var result = new HashMap<>(page.fetch(http,"fc_products_read","id","name",List.of(first, Map.of("id","asc")), ids -> {
            var items = new HashMap<String,Object>();
            new NamedParameterJdbcTemplate(db).query("""
                    SELECT p.id,p.name,b.name brand,c.name category,MIN(s.price_cent) price,
                        (SELECT MAX(id) FROM search_outbox WHERE entity_id=p.id) rev
                    FROM product_spu p JOIN category c ON c.id=p.category_id AND c.enabled=1
                    JOIN brand b ON b.id=p.brand_id AND b.enabled=1
                    JOIN product_sku s ON s.spu_id=p.id AND s.enabled=1
                    WHERE p.status='ONLINE' AND p.id IN (:ids) GROUP BY p.id,b.name,c.name
                    """,Map.of("ids",ids.keySet().stream().map(Long::valueOf).toList()), row -> {
                String id = row.getString("id");
                if (Objects.equals(ids.get(id),row.getLong("rev"))) {
                    items.put(id, Map.of("id",id,"name",row.getString("name"),"brandName",row.getString("brand"),
                            "categoryName",row.getString("category"),"minPriceCent",row.getLong("price")));
                }
            });
            return items;
        }));
        // 独立于当前页和关键词，空结果时仍可更换筛选。
        var categories = new LinkedHashMap<String, Map<String, String>>();
        var brands = new LinkedHashMap<String, Map<String, String>>();
        db.query("""
                SELECT DISTINCT c.id category_id, c.name category_name, b.id brand_id, b.name brand_name
                FROM product_spu p
                JOIN category c ON c.id=p.category_id AND c.enabled=1
                JOIN brand b ON b.id=p.brand_id AND b.enabled=1
                WHERE p.status='ONLINE'
                  AND EXISTS (SELECT 1 FROM product_sku s WHERE s.spu_id=p.id AND s.enabled=1)
                ORDER BY c.name,c.id,b.name,b.id
                """, (org.springframework.jdbc.core.RowCallbackHandler) row -> {
            String category = row.getString("category_id");
            String brand = row.getString("brand_id");
            categories.putIfAbsent(category, Map.of("id", category, "name", row.getString("category_name")));
            brands.putIfAbsent(brand, Map.of("id", brand, "name", row.getString("brand_name")));
        });
        result.put("categories", categories.values());
        result.put("brands", brands.values().stream().sorted(Comparator.comparing(option -> option.get("name"))).toList());
        return result;
    }
}
