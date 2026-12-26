package io.fluxcore.marketing;

import io.fluxcore.marketing.GrantAuditMapper.Key;
import io.fluxcore.marketing.GrantAuditMapper.Row;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
    private final Map<String, Long> recent = new LinkedHashMap<>();
    private final ClaimMapper claims;
    private final boolean requested;
    private final LinkedHashSet<Path> pending = new LinkedHashSet<>();
    private enum Path { QUEUE, HISTORY, SUMMARY }
    private ClaimMapper.Bound after;
    private ClaimMapper.Bound upper;
    private long queueStart;
    private long pages;
    private long visited;
    private Instant queueSuccess;
    private LocalDateTime sampledAt;
    private long sampledNanos;
    private int cycle;
    private int start;

    GrantReconciliation(GrantAuditMapper mapper, PlatformTransactionManager manager, ClaimMapper claims,
            @Value("${fluxcore.marketing.grant-reconciliation.queue-first-enabled:false}") boolean requested) {
        this.claims = claims;
        this.requested = requested;
        this.mapper = mapper;
        snapshot = new TransactionTemplate(manager);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @PostConstruct
    void start() {
        boolean enhanced = useQueueFirst();
        worker.scheduleWithFixedDelay(enhanced ? this::scanEnhanced : this::scan,
                0, enhanced ? 10 : 30, TimeUnit.SECONDS);
    }

    boolean useQueueFirst() {
        if (!requested) {
            return false;
        }
        try {
            if (Boolean.TRUE.equals(snapshot.execute(tx -> claims.hasAuditIndex()))) {
                return true;
            }
            LOG.error("grant audit ix_claim_audit missing or incompatible, using history only");
        } catch (RuntimeException failure) {
            LOG.error("grant audit CHECK_FAILED index check failed, using history only error={}",
                    failure.getClass().getSimpleName());
        }
        return false;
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
            remaining = history(cursor, remaining);
        }
        start = (start + 1) % cursors.length;
    }

    private int history(Cursor cursor, int remaining) {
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
        return remaining;
    }

    // An unstarted path stays ahead of newly scheduled work. Never catch up in bursts.
    void scanEnhanced() {
        long began = System.nanoTime();
        pending.add(Path.QUEUE);
        pending.add(Path.HISTORY);
        if (cycle == 0) {
            pending.add(Path.SUMMARY);
        }
        cycle = (cycle + 1) % 3;
        int remaining = 10;
        var paths = pending.iterator();
        while (paths.hasNext() && System.nanoTime() - began < BUDGET && !Thread.currentThread().isInterrupted()) {
            Path path = paths.next();
            paths.remove();
            switch (path) {
                case QUEUE -> remaining = queue(remaining);
                case HISTORY -> {
                    remaining = history(cursors[start], remaining);
                    start = (start + 1) % cursors.length;
                }
                case SUMMARY -> summarize();
            }
        }
        if (stale(System.nanoTime())) {
            LOG.warn("grant audit global STALE sampledAt={}", sampledAt);
        }
        LOG.info("grant audit cycle elapsedMs={} deferred={}",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began), pending.size());
    }

    private record QueuePage(ClaimMapper.Bound limit, List<ClaimMapper.Evidence> rows) {}

    private int queue(int remaining) {
        long now = System.nanoTime();
        if (upper == null) {
            queueStart = now;
        }
        try {
            QueuePage page = snapshot.execute(tx -> {
                var limit = upper == null ? claims.overdueBound() : upper;
                return new QueuePage(limit, limit == null ? List.of() : claims.overduePage(after, limit));
            });
            Map<String, Integer> counts = new LinkedHashMap<>();
            int missing = 0;
            for (var row : page.rows) {
                counts.merge(row.outcome(), 1, Integer::sum);
                if (row.eventId() == null) {
                    missing++;
                }
                remaining = sample(row.claimId(), row.eventId(), row.status(), row.outcome(), remaining, now);
            }
            var last = page.rows.isEmpty() ? null : page.rows.getLast().key();
            boolean complete = page.rows.size() < 50 || page.limit.equals(last);
            queueSuccess = Instant.now();
            visited += page.rows.size();
            pages++;
            var log = counts.isEmpty() ? LOG.atInfo() : LOG.atWarn();
            log.log("grant audit status=QUEUED counts={} missingOutbox={} visited={} pages={} complete={} passMs={} lastSuccess={}",
                    counts, missing, visited, pages, complete,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - queueStart), queueSuccess);
            after = complete ? null : last;
            upper = complete ? null : page.limit;
            if (complete) {
                visited = 0;
                pages = 0;
            }
        } catch (RuntimeException failure) {
            LOG.warn("grant audit CHECK_FAILED status=QUEUED error={} lastSuccess={}",
                    failure.getClass().getSimpleName(), queueSuccess);
        }
        return remaining;
    }

    boolean stale(long now) {
        return sampledAt != null && now - sampledNanos > TimeUnit.SECONDS.toNanos(90);
    }

    private void summarize() {
        long now = System.nanoTime();
        try {
            var result = snapshot.execute(tx -> claims.queueSummary());
            sampledAt = result.sampledAt();
            sampledNanos = now;
            LOG.info("grant audit global sampledAt={} queuedCount={} overdueCount={} oldestQueuedSeconds={} oldestOverdueSeconds={} elapsedMs={}",
                    sampledAt, result.queuedCount(), result.overdueCount(), result.oldestQueuedSeconds(),
                    result.oldestOverdueSeconds(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - now));
        } catch (RuntimeException failure) {
            LOG.warn("grant audit global CHECK_FAILED error={} lastSuccess={}",
                    failure.getClass().getSimpleName(), sampledAt == null ? "UNKNOWN" : sampledAt);
        }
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
                continue;
            }
            remaining = sample(row.claimId(), row.eventId(), status, outcome, remaining, now);
        }
        var log = counts.containsKey("CONFLICT") || counts.containsKey("UNRESOLVED") ? LOG.atWarn() : LOG.atInfo();
        log.log("grant audit status={} counts={} oldestUnresolvedSeconds={} elapsedMs={}",
                status, counts, oldest, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - now));
        return remaining;
    }

    private int sample(String claim, String event, String status, String outcome, int remaining, long now) {
        String key = claim + "/" + outcome;
        Long previous = recent.get(key);
        if (remaining == 0 || (previous != null && now - previous < TimeUnit.MINUTES.toNanos(5))) {
            return remaining;
        }
        recent.remove(key);
        if (recent.size() >= 1000) {
            recent.remove(recent.keySet().iterator().next());
        }
        recent.put(key, now);
        if (event == null) {
            LOG.warn("grant audit claim={} missingOutbox=true reason={}", safeId(claim), outcome);
        } else {
            String state = switch (status) {
                case "SENT", "PENDING", "DEAD" -> status;
                default -> "UNKNOWN";
            };
            LOG.warn("grant audit event={} claim={} status={} reason={}", safeId(event), safeId(claim), state, outcome);
        }
        return remaining - 1;
    }

    private static String safeId(String id) {
        return id != null && id.matches("[0-9a-fA-F-]{36}") ? id : "INVALID_ID";
    }
}
