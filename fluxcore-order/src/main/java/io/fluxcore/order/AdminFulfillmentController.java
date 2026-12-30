package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.security.OrderRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 为获授权员工提供发货查询与整单发货。
 *
 * <p>类型：class；源文件：AdminFulfillmentController.java</p>
 * <p>创建时间：2026-12-30 10:02:43</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@RestController
@Profile("order-local & payment-local & fulfillment-local")
class AdminFulfillmentController extends FulfillmentEndpoint {
    AdminFulfillmentController(ObjectMapper json, Checkout auth, FulfillmentService service) {
        super(json, auth, service);
    }

    @RequestMapping({"/api/admin/fulfillments","/api/admin/fulfillments/**"})
    ResponseEntity<?> handle(HttpServletRequest req) {
        return dispatch(req, false);
    }

    @Override
    FulfillmentService.Result execute(HttpServletRequest req, OrderRoute route, String trace) {
        var actor = auth.localActor(req, false, trace);
        auth.verifyFulfillment(actor, route == OrderRoute.SHIP);
        if (route == OrderRoute.FULFILLMENTS) {
            return new FulfillmentService.Result(200, list(service, req, null));
        }
        String no = req.getRequestURI().split("/")[4];
        var body = input(req);
        if (route == OrderRoute.SHIP) {
            check(body.size() == 2);
            return service.ship(actor, no, new FulfillmentService.Parcel(body.path("carrier").textValue(),
                    body.path("trackingNo").textValue()));
        }
        return new FulfillmentService.Result(200, service.detail(null, no));
    }
}
