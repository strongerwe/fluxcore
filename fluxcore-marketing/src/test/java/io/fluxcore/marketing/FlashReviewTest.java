package io.fluxcore.marketing;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.security.MarketingRoute;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证限时合并的本人隔离、故障恢复和秒杀反馈路径。
 *
 * <p>类型：class；源文件：FlashReviewTest.java</p>
 * <p>创建时间：2026-12-23 18:02:48</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
class FlashReviewTest {
    private final ClaimGate.Window live = new ClaimGate.Window("campaign","FLASH",7,"LIVE",0,null,null,null);

    private FlashReview create(Callable<ClaimGate.Window> probe, MarketingQueries.Snapshot view) {
        var gate = new ClaimGate(null,null) {
            @Override
            Window window(String key,boolean lock) {
                assertFalse(lock);
                try {
                    return probe.call();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        var queries = new MarketingQueries(null) {
            @Override
            Snapshot snapshot(String key,Set<Long> owners) {
                assertTrue(owners.size() <= 200);
                return view;
            }
        };
        return new FlashReview(queries,gate);
    }

    private void expect(CompletableFuture<?> reply,String code) {
        var error = assertThrows(ExecutionException.class,() -> reply.get(2,TimeUnit.SECONDS));
        assertEquals(code,assertInstanceOf(Problem.class,error.getCause()).getMessage());
    }

    @Test
    void recordsPrecedeAvailabilityAndNeverLeakAcrossOwners() {
        var view = new MarketingQueries.Snapshot(7,"LIVE",0,Map.of(1L,"mine"));
        try (var review = create(() -> live,view)) {
            var first = review.register(live,1,System.nanoTime());
            var other = review.register(live,2,System.nanoTime());
            var duplicate = review.register(live,1,System.nanoTime());
            assertEquals(new Campaigns.Result(200,"mine"),first.join());
            assertEquals(first.join(),duplicate.join());
            expect(other,"SOLD_OUT");
        }
    }

    @Test
    void recheckEpochAndRefundInFinalSnapshot() {
        for (var view : List.of(new MarketingQueries.Snapshot(8,"LIVE",0,Map.of()),
                new MarketingQueries.Snapshot(7,"LIVE",1,Map.of()),
                new MarketingQueries.Snapshot(7,"STOPPED",1,Map.of()))) {
            try (var review = create(() -> live,view)) {
                expect(review.register(live,2,System.nanoTime()),view.epoch()!=7 ? "MARKETING_UNAVAILABLE"
                        : view.state().equals("LIVE") ? "CLAIM_UNKNOWN" : "ENDED");
            }
        }
    }

    @Test
    void slowReadCannotHoldCallerOrCompleteNextGeneration() throws Exception {
        var blocked = new CountDownLatch(1);
        var entered = new CountDownLatch(1);
        var calls = new AtomicInteger();
        try (var review = create(() -> {
            if (calls.incrementAndGet()==1) {
                entered.countDown();
                blocked.await(2,TimeUnit.SECONDS);
            }
            return live;
        },new MarketingQueries.Snapshot(8,"LIVE",0,Map.of()))) {
            var old = review.register(live,2,System.nanoTime());
            assertTrue(entered.await(1,TimeUnit.SECONDS));
            var next = new ClaimGate.Window("campaign","FLASH",8,"LIVE",0,null,null,null);
            var cancelled = review.register(next,2,System.nanoTime());
            assertTrue(cancelled.cancel(false));
            expect(review.register(next,2,System.nanoTime()),"SOLD_OUT");
            expect(old,"CLAIM_UNKNOWN");
            blocked.countDown();
            assertTrue(cancelled.isCancelled());
            assertEquals("CLAIM_UNKNOWN",assertThrows(Problem.class,
                    () -> review.register(live,2,System.nanoTime()-TimeUnit.SECONDS.toNanos(1))).getMessage());
        } finally {
            blocked.countDown();
        }
    }

    @Test
    void errorsAreBoundedAndNextReadRecovers() {
        var calls = new AtomicInteger();
        try (var review = create(() -> {
            if (calls.incrementAndGet()==1) {
                throw new IllegalStateException("database unavailable");
            }
            return live;
        },new MarketingQueries.Snapshot(7,"LIVE",0,Map.of()))) {
            expect(review.register(live,2,System.nanoTime()),"MARKETING_UNAVAILABLE");
            expect(review.register(live,2,System.nanoTime()),"SOLD_OUT");
        }
    }

    @Test
    void feedbackIsPrivateAndGetOnly() {
        var path = "/api/mall/marketing/campaigns/"+UUID.randomUUID()+"/claim-feedback";
        var route = MarketingRoute.match(path);
        assertEquals(MarketingRoute.FEEDBACK,route);
        assertFalse(route.anonymous());
        assertEquals(List.of("GET"),route.methods);
        assertNull(MarketingRoute.match(path.replace("/mall/","/admin/")));
        assertNull(MarketingRoute.match(path+"/"));
    }
}
