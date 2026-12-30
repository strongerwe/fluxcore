package io.fluxcore.order;

import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import static io.fluxcore.security.OrderRoute.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证售后分端路由、写入白名单与规范化重放。
 *
 * <p>类型：class；源文件：AfterSalesTest.java</p>
 * <p>创建时间：2026-12-30 15:03:33</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
class AfterSalesTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test
    void separatedPaths() {
        String path="/after-sales/AS"+"0".repeat(32);
        assertEquals(SALE_REVIEW,match("/api/admin"+path+"/review"));
        assertEquals(SALE_RETURN,match("/api/mall"+path+"/return-shipment"));
        assertNull(match("/api/admin"+path+"/withdraw"));
        assertNull(match("/api/mall"+path+"/inspection"));
        assertNull(match("/api/mall"+path+"/review"));
    }

    @Test
    void rejectsClientMoneyAndInvalidDecisions() {
        assertThrows(Checkout.Failure.class,()->AfterSales.normalize(SALE_APPLY,
                json.createObjectNode().put("reason","OTHER").put("amountCent",1)));
        assertThrows(Checkout.Failure.class,()->AfterSales.normalize(SALE_REVIEW,
                json.createObjectNode().put("decision","REJECT").put("version",0)));
        assertThrows(Checkout.Failure.class,()->AfterSales.normalize(SALE_INSPECT,
                json.createObjectNode().put("decision","ACCEPT").put("version",-1)));
        assertThrows(Checkout.Failure.class,()->AfterSales.normalize(SALE_WITHDRAW,
                json.createObjectNode().put("version","0")));
    }

    @Test
    void sameReturnShipment() {
        var input=json.createObjectNode().put("version",1).put("carrier","SF").put("trackingNo"," ab-C001 ");
        var first=AfterSales.normalize(SALE_RETURN,input);
        assertEquals("AB-C001",first.get("trackingNo"));
        assertEquals(first,AfterSales.normalize(SALE_RETURN,input.put("trackingNo","AB-C001")));
    }
}
