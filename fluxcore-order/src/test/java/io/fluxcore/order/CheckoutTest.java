package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.security.OrderRoute;
import org.junit.jupiter.api.Test;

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
    void amountUsesLongAndRoutesAreSeparated() throws Exception {
        var line = Checkout.line("1", "2", 99, "样品", json.readTree("{\"priceCent\":999999999,\"specs\":{}}"));
        assertEquals(98999999901L, line.lineCent());
        String id = "FC" + "0".repeat(32);
        assertEquals(OrderRoute.ADMIN, OrderRoute.match("/api/admin/orders/" + id));
        assertEquals(OrderRoute.DETAIL, OrderRoute.match("/api/mall/orders/" + id));
        assertNull(OrderRoute.match("/api/admin/orders"));
        assertNull(OrderRoute.match("/api/mall/orders/" + id + "/"));
    }
}
