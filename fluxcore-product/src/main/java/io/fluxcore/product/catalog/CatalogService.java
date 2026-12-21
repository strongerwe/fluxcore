package io.fluxcore.product.catalog;

import io.fluxcore.product.catalog.CatalogAccess.Actor;
import io.fluxcore.product.catalog.CatalogStore.Kind;
import io.fluxcore.product.catalog.CatalogStore.Reference;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static io.fluxcore.product.catalog.CatalogInput.*;
import static io.fluxcore.product.catalog.CatalogMapper.*;
import static io.fluxcore.product.catalog.CatalogProblem.*;

/**
 * 按固定锁序编辑商品聚合，将权限复核、业务变更与审计置于同一事务。
 *
 * <p>类型：class；源文件：CatalogService.java</p>
 * <p>创建时间：2026-12-18 17:23:46</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Service
@Profile("product-local")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class CatalogService {
    private final CatalogStore store;
    private final CatalogMapper mapper;

    CatalogService(CatalogStore store, CatalogMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public Page<Reference> labels(Kind kind, Query q) {
        return store.labels(kind, q);
    }

    public Page<Summary> products(Query q) {
        return new Page<>(q.page(), q.size(), mapper.count(q), mapper.products(q, q.getOffset()));
    }

    public Product product(long id) {
        var current = mapper.summary(id);
        if (current == null) {
            throw missing();
        }
        return store.product(current, mapper.variants(id));
    }

    public Page<Card> visible(Query q) {
        return new Page<>(q.page(), q.size(), mapper.visibleCount(q), mapper.visible(q, q.getOffset()));
    }

    public Detail detail(long id) {
        var row = mapper.header(id);
        if (row == null) {
            throw missing();
        }
        var skus = mapper.publicVariants(id).stream()
                .map(s -> new PublicSku(s.id(), store.specs(s.specs()), s.priceCent())).toList();
        if (skus.isEmpty()) {
            throw missing();
        }
        return new Detail(row.id(), row.name(), row.categoryName(), row.brandName(), skus);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reference saveLabel(Actor actor, Kind kind, Long id, Label input) {
        Reference old = null;
        if (id == null) {
            id = store.insert("INSERT INTO " + kind.table +
                    "(code,name,created_at,updated_at) VALUES (?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                    input.code(), input.name());
        } else {
            old = store.lock(kind, id);
            if (old.version() != input.version()) {
                throw conflict();
            }
            if (old.name().equals(input.name()) && old.enabled() == input.enabled()) {
                actor.recheck().run();
                return old;
            }
            if (!input.enabled() && store.inUse(kind, id)) {
                throw conflict();
            }
            store.update("UPDATE " + kind.table +
                    " SET name=?,enabled=?,version=version+1,updated_at=UTC_TIMESTAMP(3) WHERE id=? AND version=?",
                    input.name(), input.enabled(), id, old.version());
        }
        var result = store.lock(kind, id);
        store.audit(actor, kind.name(), id, result.version(), old == null ? "CREATE" : "EDIT", old, result);
        actor.recheck().run();
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product create(Actor actor, Change input) {
        if (!store.lock(Kind.CATEGORY, input.category()).enabled()
                || !store.lock(Kind.BRAND, input.brand()).enabled()) {
            throw conflict();
        }
        long id = store.insert("""
                INSERT INTO product_spu(code,name,category_id,brand_id,created_at,updated_at)
                VALUES (?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, input.code(), input.name(), input.category(), input.brand());
        input.variants().forEach(sku -> add(id, sku));
        return finish(actor, id, "CREATE", null);
    }

    private void add(long id, Variant sku) {
        store.insert("""
                INSERT INTO product_sku(spu_id,code,specs,spec_key,price_cent,enabled,created_at,updated_at)
                VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, sku.code(), store.specs(sku.specs()), specKey(sku.specs()), sku.priceCent(), sku.enabled());
    }

    private Reference lockPair(Kind kind, long original, long target) {
        if (original == target) {
            return store.lock(kind, target);
        }
        var first = store.lock(kind, Math.min(original, target));
        var second = store.lock(kind, Math.max(original, target));
        return original < target ? second : first;
    }

    // 先按类目、品牌、SPU、SKU 的顺序获取锁，再核对预读数据。
    private Product locked(long id, long version, Change edit, boolean publishing) {
        var seen = mapper.summary(id);
        if (seen == null) {
            throw missing();
        }
        long category = id(seen.categoryId());
        long brand = id(seen.brandId());
        var c = lockPair(Kind.CATEGORY, category, edit == null ? category : edit.category());
        var b = lockPair(Kind.BRAND, brand, edit == null ? brand : edit.brand());
        var current = mapper.lock(id);
        if (!seen.equals(current) || current.version() != version) {
            throw conflict();
        }
        boolean online = publishing || current.status().equals("ONLINE");
        if ((!c.enabled() && (online || !c.id().equals(current.categoryId())))
                || (!b.enabled() && (online || !b.id().equals(current.brandId())))) {
            throw conflict();
        }
        return store.product(current, mapper.lockVariants(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product edit(Actor actor, long id, Change change) {
        var old = locked(id, change.version(), change, false);
        var summary = old.summary();
        var index = old.skus().stream().collect(Collectors.toMap(Variant::id, Function.identity()));
        var dimensions = old.skus().getFirst().specs().keySet();
        boolean changed = !summary.name().equals(change.name()) || id(summary.categoryId()) != change.category()
                || id(summary.brandId()) != change.brand();
        for (var sku : change.variants()) {
            require(dimensions.equals(sku.specs().keySet()));
            if (sku.id() == null) {
                changed = true;
                continue;
            }
            var previous = index.remove(sku.id());
            require(previous != null && previous.code().equals(sku.code()) && previous.specs().equals(sku.specs()));
            changed |= !previous.equals(sku);
        }
        require(index.isEmpty());
        if (summary.status().equals("ONLINE") && change.variants().stream().noneMatch(Variant::enabled)) {
            throw conflict();
        }
        if (!changed) {
            actor.recheck().run();
            return old;
        }
        store.update("""
                UPDATE product_spu SET name=?,category_id=?,brand_id=?,version=version+1,updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND version=? AND status=?
                """, change.name(), change.category(), change.brand(), id, change.version(), summary.status());
        for (var sku : change.variants()) {
            if (sku.id() == null) {
                add(id, sku);
            } else if (!old.skus().contains(sku)) {
                store.update("""
                        UPDATE product_sku SET price_cent=?,enabled=?,updated_at=UTC_TIMESTAMP(3)
                        WHERE id=? AND spu_id=?
                        """, sku.priceCent(), sku.enabled(), id(sku.id()), id);
            }
        }
        return finish(actor, id, "EDIT", old);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Product publish(Actor actor, long id, Status change) {
        boolean online = change.target().equals("ONLINE");
        var old = locked(id, change.version(), null, online);
        String status = old.summary().status();
        if (status.equals(change.target())) {
            actor.recheck().run();
            return old;
        }
        if ((!online && !status.equals("ONLINE")) || (online && old.skus().stream().noneMatch(Variant::enabled))) {
            throw conflict();
        }
        store.update("""
                UPDATE product_spu SET status=?,version=version+1,updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND version=? AND status=?
                """, change.target(), id, change.version(), status);
        return finish(actor, id, online ? "PUBLISH" : "UNPUBLISH", old);
    }

    private Product finish(Actor actor, long id, String action, Product old) {
        var result = product(id);
        store.audit(actor, "SPU", id, result.summary().version(), action, old, result);
        actor.recheck().run();
        return result;
    }
}
