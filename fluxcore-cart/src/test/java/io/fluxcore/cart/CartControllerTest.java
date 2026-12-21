package io.fluxcore.cart;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证数量更新的字段白名单、当前价、未知状态与大金额累加。
 *
 * <p>类型：class；源文件：CartControllerTest.java</p>
 * <p>创建时间：2026-12-20 21:16:55</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
class CartControllerTest {
    final ObjectMapper json = new ObjectMapper();

    @Test
    void replaceUsesThreeFieldsAndRechecksBuyer() {
        var store = mock(CartStore.class);
        var remote = mock(CartRemote.class);
        var recheck = mock(Runnable.class);
        var controller = new CartController(json,store,remote);
        var req = new MockHttpServletRequest("PUT","/api/mall/cart/items/7");
        req.setAttribute(TraceId.KEY,"test");
        req.setContentType("application/json");
        req.setContent("""
                {"quantity":5,"selected":false,"version":"2"}
                """.getBytes());
        when(remote.buyer(req,"test")).thenReturn(new CartRemote.Buyer(1,recheck));
        when(store.product(1,7)).thenReturn(3L);
        var item = new CartStore.Item(3,7,5,false);
        when(remote.offers(List.of(item),"test")).thenReturn(Map.of(7L,
                new CartRemote.Offer("ACTIVE","音箱",json.createObjectNode(),100)));
        assertEquals(200,controller.cart(req).getStatusCode().value());
        var order = inOrder(recheck,store);
        order.verify(recheck).run();
        order.verify(store).change(1,2,CartStore.Action.REPLACE,item);
    }

    @Test
    void staleOrMalformedDetailsCannotContributeToPrice() throws Exception {
        var detail = json.readTree("""
                {"id":"3","name":"音箱","skus":[{"id":"7","priceCent":22900,"specs":{}}]}
                """);
        assertSame(CartRemote.INVALID,CartRemote.offer(null,3,7));
        assertSame(CartRemote.INVALID,CartRemote.offer(detail,3,8));
        assertSame(CartRemote.UNKNOWN,CartRemote.offer(detail,4,7));
        var snapshot = new CartStore.Snapshot("2",List.of(new CartStore.Item(3,7,2,true)));
        var active = CartRemote.offer(detail,3,7);
        assertEquals(45800,CartController.summarize(snapshot,Map.of(7L,active)).estimatedTotalCent());
        ((com.fasterxml.jackson.databind.node.ObjectNode)detail.at("/skus/0")).put("priceCent",21900);
        assertEquals(43800,CartController.summarize(snapshot,Map.of(7L,CartRemote.offer(detail,3,7))).estimatedTotalCent());
        for (var inactive : List.of(CartRemote.INVALID,CartRemote.UNKNOWN)) {
            assertEquals(0,CartController.summarize(snapshot,Map.of(7L,inactive)).estimatedTotalCent());
        }
        var large = new CartStore.Snapshot("3",List.of(new CartStore.Item(3,7,99,true),new CartStore.Item(3,8,1,false)));
        assertEquals(98999999901L, CartController.summarize(large,Map.of(7L,
                new CartRemote.Offer("ACTIVE","音箱",json.createObjectNode(),999999999),8L,active)).estimatedTotalCent());
    }
}
