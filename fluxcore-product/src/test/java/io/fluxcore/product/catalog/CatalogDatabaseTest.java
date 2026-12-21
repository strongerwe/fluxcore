package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.fluxcore.product.catalog.CatalogAccess.Actor;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.CatalogRoute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.concurrent.*;

import static io.fluxcore.product.catalog.CatalogInput.*;
import static io.fluxcore.product.catalog.CatalogStore.Kind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

/**
 * 仅在临时 MySQL 库验证商品接口、可见性、竞争写入与事务回滚。
 *
 * <p>类型：class；源文件：CatalogDatabaseTest.java</p>
 * <p>创建时间：2026-12-18 17:25:31</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
@ActiveProfiles("product-local")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "FLUXCORE_PRODUCT_TEST", matches = "isolated")
class CatalogDatabaseTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CatalogService service;
    @Autowired JdbcTemplate db;
    @MockitoBean CatalogAccess access;

    private final Actor actor = new Actor(42, "catalog", () -> {});
    private static final String ROOT = "/api/admin/";
    private static final String MALL = "/api/mall/products";

    @BeforeEach
    void setup() {
        assertEquals("catalog_service_test", db.queryForObject("SELECT DATABASE()", String.class));
        when(access.authorize(any(), anyString(), anyList(), anyString())).thenReturn(actor);
    }

    private JsonNode call(String method, String path, Object input, int expected) throws Exception {
        var req = request(org.springframework.http.HttpMethod.valueOf(method), path)
                .header("X-Trace-Id", "catalog");
        if (input != null) {
            req.contentType("application/json")
                    .content(input instanceof String text ? text : json.writeValueAsString(input));
        }
        var response = mvc.perform(req).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(expected))
                .andExpect(header().string("X-Trace-Id", "catalog"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse();
        var result = json.readTree(response.getContentAsByteArray());
        assertEquals("catalog", result.path("traceId").textValue());
        if (expected >= 400) {
            assertTrue(result.get("data").isNull());
        }
        return result.get("data");
    }

    private ObjectNode body(String code, String category, String brand) throws Exception {
        return (ObjectNode) json.readTree("""
                {"code":"%s","name":"随行音箱","categoryId":"%s","brandId":"%s","skus":[
                {"code":"%s-A","specs":{"颜色":"橙色"},"priceCent":19900,"enabled":true},
                {"code":"%s-B","specs":{"颜色":"绿色"},"priceCent":22900,"enabled":true}]}
                """.formatted(code, category, brand, code, code));
    }

    @Test
    void allOperationsAndPublicProjection() throws Exception {
        String categories = ROOT + "categories", brands = ROOT + "brands", products = ROOT + "products";
        var category = call("POST", categories, "{\"code\":\"C1\",\"name\":\"音频\"}", 201);
        var brand = call("POST", brands, "{\"code\":\"B1\",\"name\":\"声屿\"}", 201);
        String c = category.get("id").textValue(), b = brand.get("id").textValue();
        assertEquals(1, call("GET", categories + "?code=C1", null, 200).get("total").asInt());
        assertEquals(1, call("GET", brands + "?code=B1", null, 200).get("total").asInt());
        call("PUT", brands + "/" + b, "{\"name\":\"声屿牌\",\"enabled\":true,\"version\":0}", 200);
        var draft = call("POST", products, body("S1", c, b), 201);
        String id = draft.get("id").textValue(), admin = products + "/" + id, mall = MALL + "/" + id;
        assertEquals("DRAFT", draft.get("status").asText());
        call("POST", products, body("S1", c, b), 409);
        call("GET", mall, null, 404);
        call("GET", products + "?page=2&page=1", null, 400);
        call("GET", MALL + "?code=S1", null, 400);
        call("GET", mall + "?other=1", null, 400);
        call("POST", brands, "{\"name\":\"a\",\"name\":\"b\",\"code\":\"CC\"}", 400);
        call("POST", brands, "{\"name\":\"a\",\"code\":\"CC\",\"id\":3}", 400);
        call("POST", MALL, "{}", 405);
        assertEquals(1, call("GET", products + "?code=S1&size=1", null, 200).get("total").asInt());
        var online = call("PUT", admin + "/status", "{\"version\":0,\"status\":\"ONLINE\"}", 200);
        call("PUT", categories + "/" + c, "{\"name\":\"音频\",\"enabled\":false,\"version\":0}", 409);
        assertEquals(online, call("GET", admin, null, 200));
        assertEquals(online, call("PUT", admin + "/status", "{\"version\":1,\"status\":\"ONLINE\"}", 200));
        var list = call("GET", MALL + "?keyword=随行", null, 200);
        assertEquals(1, list.get("total").asInt());
        assertEquals(19900, list.at("/items/0/minPriceCent").asInt());
        assertEquals(5, list.at("/items/0").size());
        ObjectNode edit = online.deepCopy();
        edit.remove(List.of("id", "code", "status"));
        var first = (ObjectNode) edit.at("/skus/0");
        first.put("enabled", false);
        var updated = call("PUT", admin, edit, 200);
        assertEquals(2, updated.get("version").asInt());
        call("PUT", admin, edit, 409);
        edit.put("version", 2);
        ((ObjectNode) edit.at("/skus/1")).put("enabled", false);
        call("PUT", admin, edit, 409);
        first.put("code","OTHER");
        call("PUT", admin, edit, 400);
        assertEquals(22900, call("GET", MALL + "?keyword=随行", null, 200).at("/items/0/minPriceCent").asInt());
        var detail = call("GET", mall, null, 200);
        assertEquals(5, detail.size());
        assertEquals(1, detail.get("skus").size());
        assertEquals(3, detail.at("/skus/0").size());
        assertEquals("绿色", detail.at("/skus/0/specs/颜色").asText());
        assertEquals(22900, detail.at("/skus/0/priceCent").asInt());
        call("PUT", admin + "/status", "{\"version\":2,\"status\":\"OFFLINE\"}", 200);
        call("GET", mall, null, 404);
        assertEquals(0, call("GET", MALL + "?keyword=随行", null, 200).get("total").asInt());
    }

    @Test
    void auditFailureAndPermissionLossRollBackWrites() throws Exception {
        var label = service.saveLabel(actor, CATEGORY, null, new Label("C2","回滚",true,0));
        long id = id(label.id());
        String path = ROOT + "categories/" + id;
        var update = "{\"name\":\"拒绝写入\",\"enabled\":true,\"version\":0}";
        var denied = new Actor(42, "catalog", () -> { throw new OAuth2AuthenticationException("access_denied"); });
        var timeout = new Actor(42, "catalog", () -> { throw AdminTokens.unavailable(); });
        when(access.authorize(eq(CatalogRoute.CATEGORY), eq("PUT"), anyList(), anyString()))
                .thenReturn(denied, timeout, actor);
        call("PUT", path, update, 403);
        call("PUT", path, update, 503);
        assertEquals("回滚", service.labels(CATEGORY, new Query(1, 20, null, "C2")).items().getFirst().name());
        // 若上两次事务残留了审计，本次插入将因唯一约束失败。
        db.update("""
                INSERT INTO product_audit(target_type,target_id,actor_id,action,trace_id,changes,version,created_at)
                VALUES ('CATEGORY',?,42,'EDIT','test','{}',1,UTC_TIMESTAMP(3))
                """, id);
        call("PUT", path, update, 409);
        assertEquals(label, service.labels(CATEGORY, new Query(1,20,null,"C2")).items().getFirst());
    }

    @Test
    void demotionDuringLockWaitLeavesNoVersionOrAudit() throws Exception {
        var original = service.saveLabel(actor, BRAND, null, new Label("B4", "等待锁", true, 0));
        long id = id(original.id());
        var started = new CountDownLatch(1);
        var revoked = new java.util.concurrent.atomic.AtomicBoolean();
        var pendingActor = new Actor(42, "catalog", () -> {
            if (revoked.get()) {
                throw new OAuth2AuthenticationException("access_denied");
            }
        });
        when(access.authorize(eq(CatalogRoute.BRAND), eq("PUT"), anyList(), anyString())).thenAnswer(call -> {
            started.countDown();
            return pendingActor;
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor();
             var connection = db.getDataSource().getConnection();
             var lock = connection.prepareStatement("SELECT id FROM brand WHERE id=? FOR UPDATE")) {
            connection.setAutoCommit(false);
            lock.setLong(1, id);
            try (var row = lock.executeQuery()) {
                assertTrue(row.next());
            }
            Future<JsonNode> result = pool.submit(() -> call("PUT", ROOT + "brands/" + id,
                    """
                    {"name":"应回滚","enabled":true,"version":0}
                    """, 403));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> result.get(100, TimeUnit.MILLISECONDS));
            revoked.set(true);
            connection.rollback();
            result.get(3, TimeUnit.SECONDS);
        }
        assertEquals(original, service.labels(BRAND, new Query(1,20,null,"B4")).items().getFirst());
        // 同一目标版本能够成功写入，证明首次写入的审计也已回滚。
        var saved = service.saveLabel(actor, BRAND, id, new Label(null,"授权更新",true,0));
        assertEquals(1, saved.version());
    }

    @Test
    void priceEditAndUnpublishShareOneVersion() throws Exception {
        var category = service.saveLabel(actor, CATEGORY, null, new Label("C5", "竞价类目", true, 0));
        var brand = service.saveLabel(actor, BRAND, null, new Label("B5", "竞价品牌", true, 0));
        var draft = body("S5", category.id(), brand.id()).put("name", "竞态音箱");
        long id = id(service.create(actor, change(draft, true)).summary().id());
        service.create(actor, change(body("S6", category.id(), brand.id()).put("name", "竞态音箱"), true));
        var online = service.publish(actor, id, new Status("ONLINE", 0));
        var query = new Query(1, 20, "竞态音箱", null);
        assertEquals(1, service.visible(query).total());
        var sku = online.skus().getFirst();
        var price = new Variant(sku.id(), sku.code(), sku.specs(), 20900, true);
        var edit = new Change("竞态音箱", null, id(category.id()), id(brand.id()), 1,
                List.of(price, online.skus().getLast()));
        var gate = new CyclicBarrier(2);
        boolean edited;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var update = pool.submit(() -> race(gate, () -> service.edit(actor, id, edit)));
            var remove = pool.submit(() -> race(gate, () ->
                    service.publish(new Actor(43, "offline", () -> {}), id, new Status("OFFLINE", 1))));
            edited = update.get(8, TimeUnit.SECONDS);
            assertNotEquals(edited, remove.get(8, TimeUnit.SECONDS));
        }
        var result = service.product(id);
        assertEquals(2, result.summary().version());
        assertEquals(edited ? "ONLINE" : "OFFLINE", result.summary().status());
        assertEquals(edited ? price : sku, result.skus().getFirst());
        assertEquals(online.skus().getLast(), result.skus().getLast());
        var visible = service.visible(query);
        assertEquals(edited ? 1 : 0, visible.total());
        assertEquals(visible.total(), visible.items().size());
        if (edited) {
            assertEquals(20900, visible.items().getFirst().minPriceCent());
        }
        // 运行账号只能追加审计，由隔离容器脚本核对 S5 的版本、操作及操作者。
    }

    @Test
    void publishingRequiresEnabledVariantsAndReferences() throws Exception {
        var c = service.saveLabel(actor, CATEGORY, null, new Label("C7", "发布类目", true, 0));
        var b = service.saveLabel(actor, BRAND, null, new Label("B7", "发布品牌", true, 0));
        var input = body("S7", c.id(), b.id());
        input.get("skus").forEach(row -> ((ObjectNode) row).put("enabled", false));
        var inactive = service.create(actor, change(input, true));
        var active = service.create(actor, change(body("S8", c.id(), b.id()), true));
        var publish = new Status("ONLINE", 0);
        long first = id(inactive.summary().id()), second = id(active.summary().id());
        assertEquals(409, assertThrows(CatalogProblem.class, () -> service.publish(actor, first, publish)).status);
        service.saveLabel(actor, BRAND, id(b.id()), new Label(null, b.name(), false, 0));
        assertEquals(409, assertThrows(CatalogProblem.class, () -> service.publish(actor, second, publish)).status);
        assertEquals(inactive, service.product(first));
        assertEquals(active, service.product(second));
    }

    @Test
    void publishAndDisableCannotBothWin() throws Exception {
        var c = service.saveLabel(actor, CATEGORY, null, new Label("C3","并发",true,0));
        var b = service.saveLabel(actor, BRAND, null, new Label("B3","并发",true,0));
        var product = service.create(actor, change(body("S3", c.id(), b.id()).put("name","并发商品"), true));
        long id = id(product.summary().id());
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> race(gate, () -> service.publish(actor, id, new Status("ONLINE",0))));
            var second = pool.submit(() -> race(gate, () ->
                    service.saveLabel(actor, CATEGORY, id(c.id()), new Label(null, "并发", false, 0))));
            assertNotEquals(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS));
            assertEquals(first.get(), service.product(id).summary().status().equals("ONLINE"));
        }
    }

    private boolean race(CyclicBarrier gate, Runnable operation) throws Exception {
        gate.await(3, TimeUnit.SECONDS);
        try {
            operation.run();
            return true;
        } catch (CatalogProblem e) {
            assertEquals(409, e.status);
            return false;
        }
    }
}
