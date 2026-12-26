package io.fluxcore.marketing;

import io.fluxcore.marketing.GrantAuditMapper.Key;
import io.fluxcore.marketing.GrantAuditMapper.Row;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证营销对账分页、失败重试、告警抑制和消费证据。
 *
 * <p>类型：class；源文件：GrantReconciliationTest.java</p>
 * <p>创建时间：2026-12-25 14:34:25</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
class GrantReconciliationTest {
    private final ClaimMapper claims = mock(ClaimMapper.class);
    private final GrantAuditMapper mapper = mock(GrantAuditMapper.class);
    private final DataSourceTransactionManager manager = mock(DataSourceTransactionManager.class);
    private final GrantReconciliation audit = new GrantReconciliation(mapper, manager, claims, false);
    private final LocalDateTime time = LocalDateTime.of(2026, 12, 25, 0, 0);

    private Row row(int id, String state) {
        return new Row(time, new UUID(0, id).toString(), new UUID(1, id).toString(), 150, state);
    }

    @Test
    void sampleBudgetAndChangedEvidence() {
        List<Row> rows = IntStream.range(0, 20).mapToObj(i -> row(i, "UNRESOLVED")).toList();
        assertEquals(0, audit.report("DEAD", rows, 10, 0));
        assertEquals(10, audit.report("DEAD", rows.subList(0, 10), 10, 1));
        assertEquals(9, audit.report("DEAD", List.of(row(0, "GRANTED")), 10, 2));
        assertEquals(9, audit.report("DEAD", List.of(row(1, "UNRESOLVED")), 10, TimeUnit.MINUTES.toNanos(5)));
    }

    @Test
    void failedPageDoesNotAdvanceOrStarveAnotherState() {
        when(manager.getTransaction(any())).thenAnswer(call -> {
            TransactionDefinition definition = call.getArgument(0);
            assertTrue(definition.isReadOnly());
            assertEquals(TransactionDefinition.ISOLATION_REPEATABLE_READ, definition.getIsolationLevel());
            return new SimpleTransactionStatus();
        });
        Key upper = row(101, "SKIP").key();
        when(mapper.upperBound("SENT")).thenReturn(upper);
        List<Row> first = IntStream.rangeClosed(1, 50).mapToObj(i -> row(i, "SKIP")).toList();
        when(mapper.inspectPage("SENT", null, upper)).thenReturn(first);
        when(mapper.inspectPage("SENT", first.getLast().key(), upper))
                .thenThrow(new org.springframework.dao.QueryTimeoutException("timeout"))
                .thenReturn(List.of(row(101, "GRANTED")));
        audit.scan();
        audit.scan();
        audit.scan();
        verify(mapper, times(2)).inspectPage("SENT", first.getLast().key(), upper);
        verify(mapper, times(1)).upperBound("SENT");
        verify(mapper, times(3)).upperBound("DEAD");
        audit.scan();
        verify(mapper, times(2)).upperBound("SENT");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FLUXCORE_GRANT_AUDIT_TEST", matches = "isolated")
    void verifyEvidenceInRollbackOnlyFixture() throws Exception {
        try (var campaigns = new CampaignsTest().service()) {
            JdbcTemplate db = campaigns.db;
            var factory = new SqlSessionFactoryBean();
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setLocalCacheScope(org.apache.ibatis.session.LocalCacheScope.STATEMENT);
            factory.setConfiguration(configuration);
            factory.setDataSource(db.getDataSource());
            factory.setMapperLocations(new ClassPathResource("mapper/GrantAuditMapper.xml"),
                    new ClassPathResource("mapper/ClaimMapper.xml"));
            SqlSessionFactory sessions = factory.getObject();
            var queue = new SqlSessionTemplate(sessions).getMapper(ClaimMapper.class);
            var queries = new SqlSessionTemplate(sessions).getMapper(GrantAuditMapper.class);
            new TransactionTemplate(campaigns.tx.getTransactionManager()).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String campaign = UUID.randomUUID().toString();
                db.update("""
                    INSERT INTO campaign(id,kind,title,stage,start_at,end_at,quota,creator_id,editor_id,
                    created_at,updated_at,threshold_cent,reduction_cent,use_until)
                    VALUES(?,'COUPON','audit','DRAFT',NOW(),NOW()+INTERVAL 1 HOUR,110,1,1,NOW(),NOW(),
                           100,10,NOW()+INTERVAL 2 HOUR)
                    """, campaign);
                for (int i = 1; i <= 101; i++) {
                    String claim = UUID.randomUUID().toString();
                    String event = UUID.randomUUID().toString();
                    db.update("""
                        INSERT INTO claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
                        VALUES(?,?,?,'QUEUED',UUID(),1,UUID(),NOW())
                        """, claim, campaign, i);
                    db.update("""
                        INSERT INTO marketing_outbox(event_id,aggregate_id,event_type,envelope,status,due_at,created_at)
                        VALUES(?,?,'GrantBenefit',JSON_OBJECT('eventId',?,'aggregateId',?,'eventType','GrantBenefit',
                        'payload',JSON_OBJECT('claimId',?,'campaignId',?,'customerId',?)),'AUDIT_TEST',
                        '2026-12-25 00:00:00',NOW()-INTERVAL 5 MINUTE)
                        """, event, claim, event, claim, claim, campaign, String.valueOf(i));
                }
                assertTrue(queue.hasAuditIndex());
                assertEquals(0, queue.queueSummary().overdueCount());
                db.update("UPDATE claim SET accepted_at=UTC_TIMESTAMP(6)-INTERVAL 120 SECOND WHERE campaign_id=?", campaign);
                var top = queue.overdueBound();
                var batch = queue.overduePage(null, top);
                // A later eligible record must not extend this pass.
                db.update("""
                    INSERT INTO claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
                    VALUES(UUID(),?,102,'QUEUED',UUID(),1,UUID(),UTC_TIMESTAMP(6)-INTERVAL 120 SECOND)
                    """, campaign);
                assertNotEquals(top, queue.overdueBound());
                var next = queue.overduePage(batch.getLast().key(), top);
                var tail = queue.overduePage(next.getLast().key(), top);
                assertEquals(List.of(50, 50, 1), List.of(batch.size(), next.size(), tail.size()));
                assertEquals(top, tail.getFirst().key());
                assertEquals(101, java.util.stream.Stream.of(batch, next, tail).flatMap(List::stream)
                        .map(ClaimMapper.Evidence::claimId).distinct().count());
                assertTrue(batch.stream().allMatch(r -> "UNRESOLVED".equals(r.outcome())));
                assertEquals(102, queue.queueSummary().overdueCount());
                db.update("UPDATE claim SET state='FAILED' WHERE campaign_id=? AND customer_id=102", campaign);
                assertEquals(101, queue.queueSummary().overdueCount());
                var bound = queries.upperBound("AUDIT_TEST");
                var first = queries.inspectPage("AUDIT_TEST", null, bound);
                var second = queries.inspectPage("AUDIT_TEST", first.getLast().key(), bound);
                var third = queries.inspectPage("AUDIT_TEST", second.getLast().key(), bound);
                assertEquals(50, first.size());
                assertEquals(50, second.size());
                assertEquals(1, third.size());
                assertEquals(bound, third.getFirst().key());
                assertTrue(first.stream().allMatch(r -> "UNRESOLVED".equals(r.outcome())));
                var target = first.getFirst();
                db.update("""
                    INSERT INTO marketing_inbox(event_id,aggregate_id,event_type,command_id,digest,envelope,received_at)
                    SELECT event_id,aggregate_id,event_type,event_id,SHA2(envelope,256),envelope,NOW()
                    FROM marketing_outbox WHERE event_id=?
                    """, target.eventId());
                assertOutcome(queries, bound, "CONFLICT");
                db.update("UPDATE claim SET state='FAILED',reason='COUPON_EXPIRED' WHERE id=?", target.claimId());
                assertOutcome(queries, bound, "EXPIRED");
                assertEquals(100, queue.queueSummary().queuedCount());
                db.update("UPDATE claim SET state='GRANTED',reason=NULL WHERE id=?", target.claimId());
                db.update("""
                    INSERT INTO benefit(id,claim_id,customer_id,campaign_id,rule_version,kind,issued_at,expires_at,state,holder_order_no)
                    SELECT UUID(),id,customer_id,campaign_id,1,'COUPON',NOW(),NOW()+INTERVAL 1 HOUR,'USED','test'
                    FROM claim WHERE id=?
                    """, target.claimId());
                assertOutcome(queries, bound, "GRANTED");
                db.update("UPDATE benefit SET customer_id=500 WHERE claim_id=?", target.claimId());
                assertOutcome(queries, bound, "CONFLICT");
                db.update("UPDATE claim SET state='QUEUED' WHERE id=?", target.claimId());
                db.update("""
                    UPDATE marketing_outbox SET event_type='Other'
                    WHERE aggregate_id IN (SELECT id FROM claim WHERE campaign_id=?) AND status='AUDIT_TEST'
                    """, campaign);
                var missing = queue.overduePage(null, top);
                assertTrue(missing.stream().allMatch(r -> r.eventId() == null));
                assertTrue(missing.stream().anyMatch(r -> "MISSING_OUTBOX".equals(r.outcome())));
                db.update("UPDATE claim SET state='FAILED' WHERE campaign_id=? AND id!=?", campaign, target.claimId());
                assertEquals("CONFLICT", queue.overduePage(null, top).getFirst().outcome());
                db.update("UPDATE benefit SET customer_id=501,claim_id=UUID() WHERE claim_id=?", target.claimId());
                // Even without matching benefit evidence the orphan inbox alone proves a conflict.
                assertEquals("CONFLICT", queue.overduePage(null, top).getFirst().outcome());
                db.update("UPDATE claim SET state='FAILED' WHERE id=?", target.claimId());
                assertNull(queue.overdueBound());
                assertNull(queue.queueSummary().oldestQueuedSeconds());
                assertEquals(0, queue.queueSummary().queuedCount());
            });
        }
    }

    private void assertOutcome(GrantAuditMapper queries, Key bound, String expected) {
        assertEquals(expected, queries.inspectPage("AUDIT_TEST", null, bound).getFirst().outcome());
    }

    @Test
    void enhancedRetriesIndependentlyAndRotatesHistory() {
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        var job = new GrantReconciliation(mapper, manager, claims, true);
        assertFalse(audit.useQueueFirst());
        verifyNoInteractions(claims);
        when(claims.hasAuditIndex()).thenReturn(false, true);
        assertFalse(job.useQueueFirst());
        assertTrue(job.useQueueFirst());
        var limit = new ClaimMapper.Bound(time, "end");
        when(claims.overdueBound()).thenReturn(limit);
        var page = IntStream.range(0, 50).mapToObj(i -> new ClaimMapper.Evidence(time,
                row(i, "").claimId(), row(i, "").eventId(), "SENT", "UNRESOLVED")).toList();
        when(claims.overduePage(null, limit)).thenReturn(page);
        var last = page.getLast().key();
        when(claims.overduePage(last, limit)).thenThrow(new IllegalStateException()).thenReturn(List.of());
        when(claims.queueSummary()).thenThrow(new IllegalStateException())
                .thenReturn(new ClaimMapper.Summary(time, 0, 0, null, null));
        job.scanEnhanced();
        assertEquals(10, job.report("SENT", List.of(row(0, "UNRESOLVED")), 10, System.nanoTime()));
        job.scanEnhanced();
        job.scanEnhanced();
        verify(claims, times(2)).overduePage(last, limit);
        verify(claims).overdueBound();
        verify(claims).queueSummary();
        for (String state : List.of("DEAD", "PENDING", "SENT")) {
            verify(mapper).upperBound(state);
        }
        job.scanEnhanced();
        assertFalse(job.stale(System.nanoTime()));
        assertTrue(job.stale(System.nanoTime() + TimeUnit.SECONDS.toNanos(91)));
    }
}
