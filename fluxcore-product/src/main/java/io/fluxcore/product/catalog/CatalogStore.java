package io.fluxcore.product.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.product.catalog.CatalogAccess.Actor;
import io.fluxcore.product.catalog.CatalogInput.Query;
import io.fluxcore.product.catalog.CatalogInput.Variant;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static io.fluxcore.product.catalog.CatalogMapper.*;
import static io.fluxcore.product.catalog.CatalogProblem.*;

/**
 * 在商品事务内执行基础资料访问、生成主键并保存变更审计。
 *
 * <p>类型：class；源文件：CatalogStore.java</p>
 * <p>创建时间：2026-12-18 17:23:15</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Repository
@Profile("product-local")
class CatalogStore {
    enum Kind {
        CATEGORY("category"), BRAND("brand");
        final String table;
        Kind(String table) { this.table = table; }
    }
    record Reference(String id, String code, String name, boolean enabled, long version) {}

    private static final RowMapper<Reference> LABEL = (r, n) -> new Reference(r.getString("id"),
            r.getString("code"), r.getString("name"), r.getBoolean("enabled"), r.getLong("version"));
    private final JdbcTemplate db;
    private final ObjectMapper json;

    CatalogStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    Page<Reference> labels(Kind kind, Query q) {
        String from = " FROM " + kind.table + " WHERE (? IS NULL OR code=?) AND (? IS NULL OR INSTR(name,?)>0)";
        long count = db.queryForObject("SELECT COUNT(*)" + from, Long.class,
                q.code(), q.code(), q.keyword(), q.keyword());
        var rows = db.query("SELECT id,code,name,enabled,version" + from + " ORDER BY id DESC LIMIT ? OFFSET ?",
                LABEL, q.code(), q.code(), q.keyword(), q.keyword(), q.size(), q.getOffset());
        return new Page<>(q.page(), q.size(), count, rows);
    }

    Reference lock(Kind kind, long id) {
        return db.query("SELECT id,code,name,enabled,version FROM " + kind.table + " WHERE id=? FOR UPDATE",
                LABEL, id).stream().findFirst().orElseThrow(CatalogProblem::missing);
    }

    boolean inUse(Kind kind, long id) {
        return !db.queryForList("SELECT id FROM product_spu WHERE " + kind.table +
                "_id=? AND status='ONLINE' LIMIT 1 FOR UPDATE", Long.class, id).isEmpty();
    }

    long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        int rows = db.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            return statement;
        }, keys);
        if (rows != 1 || keys.getKey() == null) {
            throw conflict();
        }
        return keys.getKey().longValue();
    }

    void update(String sql, Object... args) {
        if (db.update(sql, args) != 1) {
            throw conflict();
        }
    }

    void audit(Actor actor, String type, long id, long version, String action, Object before, Object after) {
        var changes = json.createObjectNode();
        var old = json.valueToTree(before);
        var next = json.valueToTree(after);
        next.fields().forEachRemaining(field -> {
            String key = field.getKey();
            if (!field.getValue().equals(old.path(key))) {
                var change = changes.putObject(key);
                change.set("before", old.get(key));
                change.set("after", field.getValue());
            }
        });
        update("""
                INSERT INTO product_audit(target_type,target_id,actor_id,version,action,trace_id,changes,created_at)
                VALUES (?,?,?,?,?,?,?,UTC_TIMESTAMP(3))
                """, type, id, actor.id(), version, action, actor.trace(), changes.toString());
    }

    String specs(Map<String,String> specs) {
        try {
            return json.writeValueAsString(specs);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    Map<String,String> specs(String value) {
        try {
            return json.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    Product product(Summary summary, List<SkuRow> rows) {
        return new Product(summary, rows.stream().map(row -> new Variant(row.id(), row.code(),
                specs(row.specs()), row.priceCent(), row.enabled())).toList());
    }
}
