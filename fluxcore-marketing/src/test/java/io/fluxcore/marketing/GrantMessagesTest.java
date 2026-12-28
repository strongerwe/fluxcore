package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.security.MarketingRoute;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证营销发件处置授权、排队门槛和未知提交回执。
 *
 * <p>类型：class；源文件：GrantMessagesTest.java</p>
 * <p>创建时间：2026-12-28 12:04:38</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-28
 */
class GrantMessagesTest {
    private final GrantAuditMapper events = mock(GrantAuditMapper.class);
    private final GrantDecisionMapper decisions = mock(GrantDecisionMapper.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final MockEnvironment env = new MockEnvironment();
    private final GrantMessages service = new GrantMessages(events,decisions,env,manager);
    private final String event = UUID.randomUUID().toString();
    private final String request = UUID.randomUUID().toString();
    private final String revision = "a".repeat(64);
    private final ObjectNode body = new ObjectMapper().createObjectNode().put("requestId",request)
            .put("reasonCode","BROKER_RECOVERED").put("revision",revision);

    private GrantAuditMapper.Evidence evidence(int age, boolean accepted) {
        var now = LocalDateTime.now();
        return new GrantAuditMapper.Evidence(event,"claim","campaign","DEAD",6,now,"error",
                "UNRESOLVED",now.minusSeconds(age),false,false,now,revision,accepted,false,true,true);
    }

    private void prepare() {
        env.setProperty("fluxcore.marketing.messages.enabled","true");
        env.setProperty("fluxcore.marketing.messages.requeue","true");
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(events.detail(eq(event),anyBoolean())).thenReturn(evidence(120,false));
        when(events.lockConflicts(event)).thenReturn(null);
        when(events.resume(event,6)).thenReturn(1);
        when(decisions.insert(any(GrantDecision.class))).thenReturn(1);
    }

    @Test
    void routeAndCursorFailClosed() {
        String path = "/api/admin/marketing/grant-messages/"+event+"/requeue";
        var route = MarketingRoute.match(path);
        assertFalse(route.enabled(env));
        assertFalse(route.anonymous());
        assertEquals("marketing-message:requeue",route.permission("POST"));
        assertNull(MarketingRoute.match(path.replace("/admin/","/mall/")));
        assertThrows(Problem.class,() -> service.list(Map.of("cursor",new String[]{"SENT~2026-12-28T00:00~"+event})));
        assertThrows(Problem.class,() -> service.requeue(1,event,body.put("extra",1),"trace",() -> {}));
        verifyNoInteractions(events,decisions);
    }

    @Test
    void revokedWhileWaitingCannotWrite() {
        prepare();
        assertThrows(Problem.class,() -> service.requeue(1,event,body,"trace",() -> {
            verify(events).lockEvent(event);
            throw new Problem(403,"DENIED");
        }));
        verify(events,never()).resume(anyString(),anyInt());
        verify(decisions,never()).insert(any(GrantDecision.class));
        verify(manager).rollback(any());
    }

    @Test
    void exhaustedAgainAndTooYoungRemainBlocked() {
        prepare();
        when(events.detail(event,true)).thenReturn(evidence(119,false),evidence(121,true));
        assertEquals("STATE_CHANGED",assertThrows(Problem.class,
                () -> service.requeue(1,event,body,"trace",() -> {})).getMessage());
        body.put("requestId",UUID.randomUUID().toString());
        assertEquals("ALREADY_ACCEPTED",assertThrows(Problem.class,
                () -> service.requeue(1,event,body,"trace",() -> {})).getMessage());
        verify(events,never()).resume(anyString(),anyInt());
        verify(decisions,times(2)).insert(any(GrantDecision.class));
    }

    @Test
    void commitUnknownOnlyChecksOriginalDecision() {
        prepare();
        doThrow(new TransactionSystemException("test")).when(manager).commit(any());
        assertEquals("COMMIT_UNKNOWN",assertThrows(Problem.class,
                () -> service.requeue(1,event,body,"trace",() -> {})).getMessage());
        var saved = org.mockito.ArgumentCaptor.forClass(GrantDecision.class);
        verify(decisions).insert(saved.capture());
        when(decisions.receipt(1,request)).thenReturn(saved.getValue());
        assertEquals(202,service.requeue(1,event,body,"trace",() -> {}).status());
        assertNotNull(service.receipt(1,request));
        assertEquals(404,assertThrows(Problem.class,() -> service.receipt(2,request)).status);
        assertEquals("KEY_REUSED",assertThrows(Problem.class,
                () -> service.requeue(1,event,body.put("reasonCode","TRANSPORT_FIXED"),"trace",() -> {})).getMessage());
        verify(events,times(1)).resume(event,6);
    }
}
