package io.fluxcore.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.security.OrderRoute;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 仅允许订单本人确认整单收货。
 *
 * <p>类型：class；源文件：MallFulfillmentController.java</p>
 * <p>创建时间：2026-12-30 10:02:43</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@RestController
@Profile("order-local & payment-local & fulfillment-local")
class MallFulfillmentController extends FulfillmentEndpoint {
    MallFulfillmentController(ObjectMapper json, Checkout auth, FulfillmentService service) {
        super(json, auth, service);
    }

    @RequestMapping("/api/mall/orders/{no}/receive")
    ResponseEntity<?> handle(HttpServletRequest req) {
        return dispatch(req, true);
    }

    @Override
    FulfillmentService.Result execute(HttpServletRequest req, OrderRoute route, String trace) {
        var actor = auth.authenticate(req, true, trace);
        check(input(req).isEmpty());
        return service.receive(actor, req.getRequestURI().split("/")[4]);
    }
}
