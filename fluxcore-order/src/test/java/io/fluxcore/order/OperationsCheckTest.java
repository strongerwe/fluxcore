package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import io.fluxcore.reliable.SaleEvidence;
import io.fluxcore.security.OrderRoute;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证售后核查的身份隔离、四段证据及异常判定。
 *
 * <p>类型：class；源文件：OperationsCheckTest.java</p>
 * <p>创建时间：2026-12-31 22:26:00</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
class OperationsCheckTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ObjectNode row = json.createObjectNode().put("state","COMPLETED").put("caseNo","sale")
            .put("orderNo","order").put("paymentNo","pm").put("amountCent",100).put("refundAt",1).put("restockedAt",2);
    private final ObjectNode local = domain(), pay = domain(), stock = domain();
    private final ArrayNode lines = json.createArrayNode();

    private ObjectNode domain() {
        var node = json.createObjectNode();
        node.putArray("sent");
        node.putArray("received");
        return node;
    }

    OperationsCheckTest() {
        lines.addObject().put("skuId","1").put("quantity",1);
        lines.addObject().put("skuId","2").put("quantity",2);
        pay.putArray("original").addObject().put("amountCent",100).put("paymentNo","pm")
                .put("currency","CNY").put("state","SUCCEEDED");
        stock.set("original",lines);
        stock.set("confirmed",lines);
        stock.set("restocked",lines.deepCopy());
        pay.putArray("ledger").addObject().put("caseNo","sale").put("orderNo","order").put("paymentNo","pm")
                .put("commandId","a").put("refundNo","r").put("currency","CNY").put("amountCent",100);
        stock.putArray("ledger").addObject().put("caseNo","sale").put("orderNo","order")
                .put("commandId","c").put("refundNo","r");
        send(local,pay,"RefundPayment","a","a");
        send(pay,local,"PaymentRefunded","b","a");
        send(local,stock,"RestockOrder","c","c");
        send(stock,local,"OrderRestocked","d","c");
    }

    private void send(ObjectNode from,ObjectNode to,String type,String id,String command) {
        var event = from.withArray("sent").addObject().put("eventId",id).put("eventType",type)
                .put("commandId",command).put("digest",id.toUpperCase().repeat(64)).put("conflict",0).put("status","SENT");
        to.withArray("received").add(event.deepCopy().put("status","DONE"));
    }

    private JsonNode inspect(JsonNode payment,JsonNode inventory) {
        return json.valueToTree(OperationsCheck.reconcile(row,local,payment,inventory,lines));
    }

    @Test
    void checksAllFourLegsAndEverySku() {
        var result = inspect(pay,stock);
        assertEquals("CONSISTENT",result.path("conclusion").asText());
        assertEquals(4,result.path("steps").size());
        assertTrue(result.path("steps").valueStream().allMatch(s -> s.path("deadLetter").asText().equals("UNKNOWN")));
        ((ObjectNode)stock.at("/restocked/1")).put("quantity",1);
        assertEquals("CONFLICT",inspect(pay,stock).path("conclusion").asText());
    }

    @Test
    void timeoutDoesNotBecomeNegativeEvidence() {
        assertEquals("UNKNOWN",inspect(MissingNode.getInstance(),stock).path("conclusion").asText());
        assertEquals("UNKNOWN",inspect(pay,MissingNode.getInstance()).at("/steps/2/ledger").asText());
    }

    @Test
    void wrongAmountAndReusedIdentityConflict() {
        ((ObjectNode)pay.at("/ledger/0")).put("amountCent",99);
        assertEquals("CONFLICT",inspect(pay,stock).path("conclusion").asText());
        ((ObjectNode)pay.at("/ledger/0")).put("amountCent",100);
        ((ObjectNode)local.at("/received/0")).put("digest","other");
        assertEquals("CONFLICT",inspect(pay,stock).path("conclusion").asText());
    }

    @Test
    void oldCaseCannotBorrowNewRefund() {
        row.put("state","WITHDRAWN").put("caseNo","old").remove(List.of("restockedAt","refundAt"));
        for (var source : List.of(local,pay,stock)) {
            source.putArray("received");
            source.putArray("sent");
        }
        assertEquals("NOT_STARTED",inspect(pay,stock).at("/steps/0/ledger").asText());
    }

    @Test
    void missingFieldsNeverProveAbsence() {
        pay.put("checkedAt",java.time.Instant.now().toString());
        OperationsCheck.validate(pay,true);
        ((ObjectNode)pay.at("/original/0")).remove("paymentNo");
        assertThrows(IllegalArgumentException.class,() -> OperationsCheck.validate(pay,true));
    }

    @Test
    void restrictsPathsAndServiceTokens() {
        String root = "/api/admin/operations/after-sales/";
        String sale = "AS"+"A".repeat(32);
        for (String suffix : List.of("exceptions","checks","checks/"+sale,"recoveries")) {
            var route = OrderRoute.match(root+suffix);
            assertSame(OrderRoute.SALE_OPS,route);
            assertFalse(route.mall());
            assertEquals(List.of("GET"),route.methods);
        }
        for (String path : List.of(root+"checks/"+sale+"/recoveries",root+"checks%2F"+sale,
                root+"checks/",root.replace("admin","mall")+"checks")) {
            assertNull(OrderRoute.match(path));
        }
        String key = "a".repeat(64);
        assertTrue(SaleEvidence.authorized(key,List.of("Bearer "+key)));
        assertFalse(SaleEvidence.authorized(key,List.of("Bearer staff")));
        assertFalse(SaleEvidence.authorized(key,List.of("Bearer "+key,"Bearer "+key)));
        assertFalse(SaleEvidence.authorized(key,List.of()));
    }

    @Test
    void revocationStopsDirectReadsBeforeEvidenceCollection() {
        var auth = mock(Checkout.class);
        var controller = new OperationsController(json,auth,null,null,null);
        var req = new MockHttpServletRequest("GET","/api/admin/operations/after-sales/checks");
        var actor = new Checkout.Actor(1,"ignored","trace",0);
        when(auth.localActor(req,false,null)).thenReturn(actor);
        var profile = json.createObjectNode().put("id","1");
        profile.putArray("permissions").add("after-sales:read").add("marketing-message:read");
        when(auth.get(actor,18082,"admin/me")).thenReturn(profile);
        assertEquals(403,controller.read(req).getStatusCode().value());
        req.setMethod("POST");
        assertEquals(405,controller.read(req).getStatusCode().value());
    }
}
