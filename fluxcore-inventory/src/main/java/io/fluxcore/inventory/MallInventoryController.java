package io.fluxcore.inventory;

import io.fluxcore.security.InventoryRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 核对公开商品的规格归属并仅返回可售状态。
 *
 * <p>类型：class；源文件：MallInventoryController.java</p>
 * <p>创建时间：2026-12-19 10:31:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@RestController
@Profile("inventory-local")
final class MallInventoryController extends InventoryEndpoint {
    MallInventoryController(InventoryAccess access, StockService stock) { super(access,stock); }

    @RequestMapping("/api/mall/products/{product}/skus/{sku}/availability")
    ResponseEntity<?> availability(HttpServletRequest request) { return handle(request,true); }

    @Override
    Object dispatch(InventoryRoute route, HttpServletRequest request, InventoryAccess.Actor actor, String trace) {
        String[] path = request.getRequestURI().split("/");
        long product = id(path[4]), sku = id(path[6]);
        access.verifySku(product,sku,null,trace);
        return Map.of("status",stock.availability(sku,product));
    }
}
