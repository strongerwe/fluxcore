package io.fluxcore.marketing;

import io.fluxcore.marketing.GrantAuditMapper.Key;
import io.fluxcore.marketing.GrantAuditMapper.Row;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 在独立线程中分批核对营销发放证据并限量报告异常。
 *
 * <p>类型：class；源文件：GrantReconciliation.java</p>
 * <p>创建时间：2026-12-25 14:28:57</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
@Component
@Profile("marketing-local")
@ConditionalOnProperty(name = "fluxcore.marketing.grant-reconciliation.enabled", havingValue = "true")
class GrantReconciliation {
    private static final Logger LOG = LoggerFactory.getLogger(GrantReconciliation.class);
    private static final long BUDGET = TimeUnit.SECONDS.toNanos(3);
    private final GrantAuditMapper mapper;
    private final TransactionTemplate snapshot;
    private final java.util.concurrent.ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("grant-audit").factory());
    private final Cursor[] cursors = {new Cursor("DEAD"), new Cursor("PENDING"), new Cursor("SENT")};
    private final Map<String, Sample> recent = new LinkedHashMap<>();
    private int start;

    GrantReconciliation(GrantAuditMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        snapshot = new TransactionTemplate(manager);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @PostConstruct
    void start() {
        worker.scheduleWithFixedDelay(this::scan, 0, 30, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    private static final class Cursor {
        final String status;
        Key after;
        Key upper;
        Instant lastSuccess;
        long began;
        long visited;

        Cursor(String status) {
            this.status = status;
        }
    }

    private record Page(Key upper, List<Row> rows) {}
    private record Sample(String outcome, long at) {}

    private Page read(Cursor cursor) {
        Key upper = cursor.upper == null ? mapper.upperBound(cursor.status) : cursor.upper;
        return new Page(upper, upper == null ? List.of() : mapper.inspectPage(cursor.status, cursor.after, upper));
    }

    void scan() {
        long began = System.nanoTime();
        int remaining = 10;
        for (int i = 0; i < cursors.length; i++) {
            if (System.nanoTime() - began >= BUDGET || Thread.currentThread().isInterrupted()) {
                break;
            }
            Cursor cursor = cursors[(start + i) % cursors.length];
            long now = System.nanoTime();
            if (cursor.upper == null) {
                cursor.began = now;
            }
            try {
                Page page = snapshot.execute(tx -> read(cursor));
                remaining = report(cursor.status, page.rows, remaining, now);
                Key last = page.rows.isEmpty() ? null : page.rows.getLast().key();
                boolean complete = last == null || last.equals(page.upper) || page.rows.size() < 50;
                cursor.lastSuccess = Instant.now();
                cursor.visited += page.rows.size();
                LOG.info("grant audit status={} visited={} complete={} passMs={} lastSuccess={}",
                        cursor.status, cursor.visited, complete,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cursor.began), cursor.lastSuccess);
                cursor.after = complete ? null : last;
                cursor.upper = complete ? null : page.upper;
                if (complete) {
                    cursor.visited = 0;
                }
            } catch (RuntimeException failure) {
                // Database exceptions may contain bound values or the full query.
                LOG.warn("grant audit CHECK_FAILED status={} error={} lastSuccess={}",
                        cursor.status, failure.getClass().getSimpleName(), cursor.lastSuccess);
            }
        }
        start = (start + 1) % cursors.length;
    }

    int report(String status, List<Row> rows, int remaining, long now) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        long oldest = 0;
        for (Row row : rows) {
            String outcome = row.outcome();
            counts.merge(outcome, 1, Integer::sum);
            if ("UNRESOLVED".equals(outcome)) {
                oldest = Math.max(oldest, row.ageSeconds());
            }
            if ("SKIP".equals(outcome)) {
                continue;
            }
            if (!"DEAD".equals(status) && !"CONFLICT".equals(outcome) && !"UNRESOLVED".equals(outcome)) {
                recent.remove(row.eventId());
                continue;
            }
            Sample previous = recent.get(row.eventId());
            String category = status + "/" + outcome;
            if (remaining == 0 || (previous != null && category.equals(previous.outcome)
                    && now - previous.at < TimeUnit.MINUTES.toNanos(5))) {
                continue;
            }
            recent.remove(row.eventId());
            if (recent.size() >= 1000) {
                recent.remove(recent.keySet().iterator().next());
            }
            recent.put(row.eventId(), new Sample(category, now));
            remaining--;
            LOG.warn("grant audit event={} claim={} status={} reason={}",
                    safeId(row.eventId()), safeId(row.claimId()), status, outcome);
        }
        var log = counts.containsKey("CONFLICT") || counts.containsKey("UNRESOLVED") ? LOG.atWarn() : LOG.atInfo();
        log.log("grant audit status={} counts={} oldestUnresolvedSeconds={} elapsedMs={}",
                status, counts, oldest, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - now));
        return remaining;
    }

    private static String safeId(String id) {
        return id != null && id.matches("[0-9a-fA-F-]{36}") ? id : "INVALID_ID";
    }
}
