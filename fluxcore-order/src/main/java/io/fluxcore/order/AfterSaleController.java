package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.security.OrderRoute;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 分端校验售后请求、登录身份及写入回执号。
 *
 * <p>类型：class；源文件：AfterSaleController.java</p>
 * <p>创建时间：2026-12-30 14:44:27</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@RestController
@Profile("order-local & payment-local & fulfillment-local & after-sales-local")
class AfterSaleController extends FulfillmentEndpoint {
    private final AfterSales sales;

    AfterSaleController(ObjectMapper json, Checkout auth, FulfillmentService service, AfterSales sales) {
        super(json.copy().enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS),auth,service);
        this.sales = sales;
    }

    @RequestMapping({"/api/admin/after-sales","/api/admin/after-sales/**"})
    ResponseEntity<?> admin(HttpServletRequest req) {
        return dispatch(req,false);
    }

    @RequestMapping({"/api/mall/after-sales/**","/api/mall/orders/{no}/after-sales"})
    ResponseEntity<?> mall(HttpServletRequest req) {
        return dispatch(req,true);
    }

    @Override
    FulfillmentService.Result execute(HttpServletRequest req, OrderRoute route, String trace) {
        var actor = auth.localActor(req,route.mall(),trace);
        String[] path = req.getRequestURI().split("/");
        String ref = path.length>4 ? path[4] : "";
        if (req.getMethod().equals("GET")) {
            check(req.getContentLengthLong()<=0 && req.getHeader("Transfer-Encoding")==null);
            String query = req.getQueryString();
            check(query==null || query.matches("[a-zA-Z]+=[a-zA-Z0-9_-]+(&[a-zA-Z]+=[a-zA-Z0-9_-]+)*"));
            var params = new TreeMap<String,String>();
            var allowed = switch (route) {
                case SALE_APPLY -> Set.of("cursor");
                case SALE_LIST -> Set.of("cursor","state","orderNo","caseNo");
                default -> Set.<String>of();
            };
            req.getParameterMap().forEach((k,v) -> {
                check(allowed.contains(k) && v.length==1);
                params.put(k,v[0]);
            });
            return new FulfillmentService.Result(200,sales.read(actor,route,ref,path[path.length-1],params));
        }
        var keys = Collections.list(req.getHeaders("Idempotency-Key"));
        check(keys.size()==1 && keys.getFirst().matches("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}"));
        return sales.write(actor,route,ref,keys.getFirst(),input(req));
    }
}
