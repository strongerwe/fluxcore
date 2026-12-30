package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.security.OrderRoute;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证报价输入白名单、两端路由及大额商品的整数分计算。
 *
 * <p>类型：class；源文件：CheckoutTest.java</p>
 * <p>创建时间：2026-12-20 21:49:20</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
class CheckoutTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void rejectInjectedFieldsAndNumericIds() throws Exception {
        var cart = json.readTree("""
                {"source":"CART","cartVersion":"0","addressId":"1","addressVersion":"3"}
                """);
        assertEquals("0", OrderController.intent(cart).cartVersion());
        var changed = (com.fasterxml.jackson.databind.node.ObjectNode) cart;
        for (String key : new String[]{"customerId", "amountCent", "quantity", "skuId"}) {
            changed.put(key, 1);
            assertThrows(Problem.class, () -> OrderController.intent(changed));
            changed.remove(key);
        }
        changed.put("addressId", 1);
        assertThrows(Problem.class, () -> OrderController.intent(changed));
    }

    @Test
    void fulfillmentScopesAndRoutesDoNotInheritOrderRead() throws Exception {
        String no = "FC" + "1".repeat(32);
        String path = "/api/admin/fulfillments/" + no;
        assertFalse(OrderRoute.match(path).mall());
        assertEquals(OrderRoute.SHIP, OrderRoute.match(path + "/ship"));
        assertEquals(java.util.List.of("POST"), OrderRoute.SHIP.methods);
        assertTrue(OrderRoute.match("/api/mall/orders/" + no + "/receive").mall());
        assertNull(OrderRoute.match(path + "/receive"));
        assertNull(OrderRoute.match(path + "%2Fship"));
        assertNull(OrderRoute.match(path + "/ship/"));
        var remote = mock(Checkout.class, CALLS_REAL_METHODS);
        var employee = new Checkout.Actor(8L,"","trace",Long.MAX_VALUE);
        var profile = json.createObjectNode().put("id","8").put("role","ADMIN");
        var permissions = profile.putArray("permissions").add("order:read");
        doReturn(profile).when(remote).get(employee,18082,"admin/me");
        assertThrows(Checkout.Failure.class, () -> remote.verifyFulfillment(employee,false));
        permissions.add("fulfillment:read");
        remote.verifyFulfillment(employee,false);
        assertThrows(Checkout.Failure.class, () -> remote.verifyFulfillment(employee,true));
        permissions.add("fulfillment:ship");
        remote.verifyFulfillment(employee,true);
        profile.put("role","READ_ONLY");
        assertThrows(Checkout.Failure.class, () -> remote.verifyFulfillment(employee,true));
    }

    @Test
    void amountUsesLongAndRoutesAreSeparated() throws Exception {
        var line = Checkout.line("1", "2", 99, "样品", json.readTree("{\"priceCent\":999999999,\"specs\":{}}"));
        assertEquals(98999999901L, line.lineCent());
        String id = "FC" + "0".repeat(32);
        assertEquals(OrderRoute.ADMIN, OrderRoute.match("/api/admin/orders/" + id));
        assertEquals(OrderRoute.DETAIL, OrderRoute.match("/api/mall/orders/" + id));
        assertNull(OrderRoute.match("/api/admin/orders"));
        assertNull(OrderRoute.match("/api/mall/orders/" + id + "/"));
    }

    @Test
    void previewUsesOnlyThisRequestsAddressAndSubmitReadsItAgain() throws Exception {
        var request = new MockHttpServletRequest();
        var actor = new Checkout.Actor(7, "Bearer test", "trace", Long.MAX_VALUE);
        var book = json.readTree("""
                {"version":"3","items":[{"id":"1","recipient":"A","phone":"B","province":"C",
                "city":"D","district":"E","detail":"F"}]}
                """);
        var intent = new Checkout.Intent("DIRECT", "1", "3", null, "21", "31", 1);
        try (var checkout = spy(new Checkout(json))) {
            doReturn(actor).when(checkout).localActor(request, true, "trace");
            doReturn(book, json.readTree("{\"version\":\"4\",\"items\":[]}"))
                    .when(checkout).get(actor, 18082, "mall/addresses");
            doReturn(json.readTree("""
                    {"id":"21","name":"商品","skus":[{"id":"31","priceCent":100,"specs":{}}]}
                    """)).when(checkout).get(actor, 18083, "mall/products/21");
            doReturn(json.readTree("{\"status\":\"IN_STOCK\"}")).when(checkout)
                    .get(actor, 18084, "mall/products/21/skus/31/availability");
            checkout.configure(new MockEnvironment().withProperty("fluxcore.order.preview.combined-address-enabled", "true"));
            var preview = checkout.previewIdentity(request, "trace");
            assertEquals(100, checkout.quote(preview, intent).amountCent());
            verify(checkout).get(actor, 18082, "mall/addresses");
            verify(checkout, never()).verifyActor(any(), anyBoolean());
            assertEquals("ADDRESS_CHANGED", assertThrows(Checkout.Failure.class,
                    () -> checkout.quote(actor, intent)).getMessage());
            verify(checkout, times(2)).get(actor, 18082, "mall/addresses");
            checkout.configure(new MockEnvironment());
            doReturn(json.readTree("{\"id\":\"7\"}")).when(checkout).get(actor, 18082, "mall/me");
            assertNull(checkout.previewIdentity(request, "trace").book());
            verify(checkout).get(actor, 18082, "mall/me");
        }
    }

    @Test
    void malformedAddressOrUnavailableIdentityStopsBeforeOrderAccess() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/mall/order-previews");
        request.setAttribute(io.fluxcore.common.TraceId.KEY, "trace");
        var actor = new Checkout.Actor(7, "Bearer test", "trace", Long.MAX_VALUE);
        var store = mock(OrderStore.class);
        var env = new MockEnvironment().withProperty("fluxcore.order.preview.combined-address-enabled", "true");
        try (var checkout = spy(new Checkout(json))) {
            checkout.configure(env);
            var controller = new OrderController(null, json, store, checkout, null, env, null);
            request.addHeader("Authorization", "Bearer x");
            request.addHeader("Authorization", "Bearer y");
            assertThrows(OAuth2AuthenticationException.class, () -> checkout.previewIdentity(request, "trace"));
            doReturn(actor).when(checkout).localActor(request, true, "trace");
            doReturn(json.readTree("{\"version\":\"1\",\"items\":[{}]}"))
                    .doThrow(io.fluxcore.security.AdminTokens.unavailable())
                    .doThrow(io.fluxcore.security.AdminTokens.invalid())
                    .when(checkout).get(actor, 18082, "mall/addresses");
            for (int status : new int[]{503, 503, 401}) {
                assertEquals(status, controller.orders(request).getStatusCode().value());
            }
            verify(checkout, never()).verifyActor(any(), anyBoolean());
            verifyNoInteractions(store);
        }
    }
}
