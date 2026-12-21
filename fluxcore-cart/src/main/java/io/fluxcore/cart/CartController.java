package io.fluxcore.cart;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.TraceId;
import io.fluxcore.mall.PrivateEndpoint;
import io.fluxcore.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 按已核实的消费者访问购物车，按当前可见商品计算参考金额。
 *
 * <p>类型：class；源文件：CartController.java</p>
 * <p>创建时间：2026-12-20 21:12:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@RestController
@Profile("cart-local")
final class CartController extends PrivateEndpoint {
    private final CartStore store;
    private final CartRemote remote;

    CartController(ObjectMapper json, CartStore store, CartRemote remote) {
        super(json);
        this.store = store;
        this.remote = remote;
    }

    @RequestMapping({"/api/mall/cart", "/api/mall/cart/**"})
    ResponseEntity<?> cart(HttpServletRequest request) {
        return handle(request,true,() -> {
            var route = MallRoute.match(request.getRequestURI());
            String trace = (String) request.getAttribute(TraceId.KEY);
            var buyer = remote.buyer(request,trace);
            long owner = buyer.id();
            var body = input(request);
            if (route==MallRoute.VERSION) {
                return Map.of("version",store.version(owner));
            }
            if (route==MallRoute.CART) {
                var snapshot = store.read(owner);
                return summarize(snapshot,remote.offers(snapshot.items(),trace));
            }
            long version = number(body.path("version").textValue(),true);
            boolean add = route==MallRoute.ADD;
            long sku = number(add ? body.path("skuId").textValue() : request.getRequestURI().split("/")[5],false);
            if ("DELETE".equals(request.getMethod())) {
                return store.change(owner,version,CartStore.Action.REMOVE,new CartStore.Item(0,sku,0,false));
            }
            check(body.size()==(add ? 4 : 3) && (add || body.path("selected").isBoolean()));
            var q = body.path("quantity");
            check(q.isIntegralNumber() && q.canConvertToInt() && q.intValue()>0 && q.intValue()<=99);
            long product = add ? number(body.path("productId").textValue(),false) : store.product(owner,sku);
            var item = new CartStore.Item(product,sku,q.intValue(),add || body.get("selected").booleanValue());
            var offer = remote.offers(List.of(item),trace).get(sku);
            if (offer==CartRemote.UNKNOWN) {
                throw AdminTokens.unavailable();
            }
            if (offer==CartRemote.INVALID) {
                throw new Problem(409,"ITEM_UNAVAILABLE");
            }
            buyer.check().run();
            return store.change(owner,version,add ? CartStore.Action.ADD : CartStore.Action.REPLACE,item);
        });
    }

    record Line(String productId, String skuId, int quantity, boolean selected, String state,
                String name, JsonNode specs, Integer priceCent) {}
    record Cart(String version, List<Line> items, long estimatedTotalCent) {}

    static Cart summarize(CartStore.Snapshot snapshot, Map<Long,CartRemote.Offer> offers) {
        long total = 0;
        var lines = new ArrayList<Line>();
        for (var item : snapshot.items()) {
            var offer = offers.get(item.sku());
            if (item.selected() && offer.priceCent()!=null) {
                total += (long) offer.priceCent()*item.quantity();
            }
            lines.add(new Line(Long.toString(item.product()),Long.toString(item.sku()),item.quantity(),
                    item.selected(),offer.state(),offer.name(),offer.specs(),offer.priceCent()));
        }
        return new Cart(snapshot.version(),lines,total);
    }
}
