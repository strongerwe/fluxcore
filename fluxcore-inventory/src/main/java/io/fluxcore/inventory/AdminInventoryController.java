package io.fluxcore.inventory;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.security.InventoryRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.UUID;

import static io.fluxcore.inventory.StockProblem.require;

/**
 * 限定后台库存读写字段并按当前员工核对回执。
 *
 * <p>类型：class；源文件：AdminInventoryController.java</p>
 * <p>创建时间：2026-12-19 10:31:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@RestController
@Profile("inventory-local")
final class AdminInventoryController extends InventoryEndpoint {
    private final ObjectMapper json;
    AdminInventoryController(InventoryAccess access, StockService stock, ObjectMapper json) {
        super(access,stock);
        this.json = json;
    }

    @RequestMapping({"/api/admin/inventory/skus/{sku}", "/api/admin/inventory/skus/{sku}/initializations",
            "/api/admin/inventory/skus/{sku}/adjustments", "/api/admin/inventory/skus/{sku}/movements",
            "/api/admin/inventory/receipts/{requestId}"})
    ResponseEntity<?> inventory(HttpServletRequest request) { return handle(request,false); }

    @Override
    Object dispatch(InventoryRoute route, HttpServletRequest request, InventoryAccess.Actor actor, String trace) {
        String key = request.getRequestURI().split("/")[5];
        if (route == InventoryRoute.RECEIPT) {
            return stock.receipt(actor.id(), UUID.fromString(key));
        }
        long sku = id(key);
        if (route == InventoryRoute.BALANCE) {
            return stock.balance(sku);
        }
        if (route == InventoryRoute.MOVEMENTS) {
            String query = request.getQueryString();
            require(query == null || query.matches("beforeId=[1-9][0-9]{0,18}"));
            return stock.movements(sku,query == null ? Long.MAX_VALUE : id(query.substring(9)));
        }
        var change = parse(request,sku,route == InventoryRoute.INIT);
        return stock.write(actor.id(),trace,change,
                () -> access.verifySku(change.productId(),sku,request.getHeader("Authorization"),trace),actor.recheck());
    }

    private StockService.Change parse(HttpServletRequest request, long sku, boolean init) {
        try {
            require(request.getContentType()!=null &&
                    MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(request.getContentType())));
            JsonNode input = json.readTree(request.getInputStream());
            require(input != null && input.isObject() && input.size()==(init?4:5));
            JsonNode amount = input.path(init?"quantity":"delta");
            require(amount.isIntegralNumber() && amount.canConvertToInt());
            String requestId = input.path("requestId").textValue();
            require(requestId != null && UUID.fromString(requestId).toString().equalsIgnoreCase(requestId));
            return new StockService.Change(id(input.path("productId").textValue()),sku,UUID.fromString(requestId),
                    init?null:id(input.path("version").textValue()),amount.intValue(),input.path("reason").textValue());
        } catch (IOException | IllegalArgumentException e) {
            throw new StockProblem(400,"INVALID_ARGUMENT");
        }
    }
}
