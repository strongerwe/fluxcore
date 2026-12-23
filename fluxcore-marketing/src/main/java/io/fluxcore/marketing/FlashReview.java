package io.fluxcore.marketing;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.marketing.Campaigns.Result;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import static java.util.concurrent.TimeUnit.*;

/**
 * 合并秒杀名额暂空后的只读复核，按活动代次和本人记录独立回复。
 *
 * <p>类型：class；源文件：FlashReview.java</p>
 * <p>创建时间：2026-12-23 17:57:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
final class FlashReview implements AutoCloseable {
    private record Key(String campaign,long epoch) {}
    private record Pending(long owner,long deadline,CompletableFuture<Result> reply) {}
    private final Map<Key,Group> groups = new HashMap<>();
    private int waiting;
    private int peak;
    private final LongAdder probes = new LongAdder();
    private final LongAdder batches = new LongAdder();
    private final LongAdder rejected = new LongAdder();
    private final LongAdder unresolved = new LongAdder();
    private boolean closed;
    private final MarketingQueries queries;
    private final ClaimGate gate;
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("flash-timeout-",0).factory());
    private final ThreadPoolExecutor readers = new ThreadPoolExecutor(2,2,0,MILLISECONDS,
            new ArrayBlockingQueue<>(64),Thread.ofPlatform().daemon().name("flash-read-",0).factory());

    FlashReview(MarketingQueries queries, ClaimGate gate) {
        this.queries = queries;
        this.gate = gate;
        timer.setRemoveOnCancelPolicy(true);
    }

    synchronized CompletableFuture<Result> register(ClaimGate.Window window,long owner,long start) {
        var key = new Key(window.key(),window.epoch());
        var group = groups.get(key);
        if (closed || waiting >= 4096 || (group == null ? groups.size() >= 64 : group.pending.size() >= 1024)) {
            rejected.increment();
            throw unavailable();
        }
        long now = System.nanoTime();
        long budget = Math.min(MILLISECONDS.toNanos(500),MILLISECONDS.toNanos(600)-(now-start));
        if (budget <= 0) {
            unresolved.increment();
            throw unknown();
        }
        var item = new Pending(owner,now+budget,new CompletableFuture<>());
        var target = groups.computeIfAbsent(key,Group::new);
        target.pending.add(item);
        waiting++;
        peak = Math.max(peak,waiting);
        var timeout = timer.schedule(() -> item.reply.completeExceptionally(unknown()),budget,NANOSECONDS);
        item.reply.whenComplete((result,error) -> {
            if (error instanceof Problem problem && "CLAIM_UNKNOWN".equals(problem.getMessage())) {
                unresolved.increment();
            }
            timeout.cancel(false);
            remove(target,item);
        });
        if (group == null) {
            target.schedule(10);
        }
        return item.reply;
    }

    synchronized void report() {
        long refused = rejected.sumThenReset();
        long missed = unresolved.sumThenReset();
        if (peak > 0 || refused > 0 || missed > 0) {
            org.slf4j.LoggerFactory.getLogger(FlashReview.class).info(
                    "秒杀复核 waiting={} peak={} probes={} batches={} rejected={} unknown={}",
                    waiting,peak,probes.sumThenReset(),batches.sumThenReset(),refused,missed);
        }
        peak = waiting;
    }

    private synchronized void remove(Group group,Pending item) {
        if (group.pending.remove(item)) {
            waiting--;
        }
        if (group.pending.isEmpty()) {
            groups.remove(group.key,group);
        }
    }

    private static Problem unavailable() {
        return new Problem(503,"MARKETING_UNAVAILABLE");
    }

    private static Problem unknown() {
        return new Problem(503,"CLAIM_UNKNOWN");
    }

    // 每个活动代次串行探测，读库和响应时不占用登记锁。
    private final class Group {
        final Key key;
        final Set<Pending> pending = new LinkedHashSet<>();

        Group(Key key) {
            this.key = key;
        }

        List<Pending> snapshot() {
            synchronized (FlashReview.this) {
                return List.copyOf(pending);
            }
        }

        void schedule(long delay) {
            synchronized (FlashReview.this) {
                if (!closed && !pending.isEmpty()) {
                    timer.schedule(this::dispatch,delay,MILLISECONDS);
                }
            }
        }

        void dispatch() {
            try {
                readers.execute(this::probe);
            } catch (RejectedExecutionException e) {
                rejected.increment();
                fail();
            }
        }

        void fail() {
            for (var item : snapshot()) {
                item.reply.completeExceptionally(unavailable());
            }
            schedule(25);
        }

        void probe() {
            try {
                if (snapshot().isEmpty()) {
                    return;
                }
                probes.increment();
                var w = gate.window(key.campaign,false);
                boolean all = w.epoch()!=key.epoch || !w.state().equals("LIVE") || w.left()==0;
                var batch = new LinkedHashMap<Long,List<Pending>>();
                for (var item : snapshot()) {
                    if (all || item.deadline-System.nanoTime() <= MILLISECONDS.toNanos(50)) {
                        batch.computeIfAbsent(item.owner,id -> new ArrayList<>()).add(item);
                        if (batch.size() == 200) {
                            resolve(batch);
                            batch.clear();
                        }
                    }
                }
                if (!batch.isEmpty()) {
                    resolve(batch);
                }
                schedule(25);
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(FlashReview.class).warn("秒杀反馈复核失败 {}",e.getClass().getSimpleName());
                fail();
            }
        }

        void resolve(Map<Long,List<Pending>> batch) {
            batch.values().removeIf(list -> list.stream().allMatch(item -> item.reply.isDone()));
            if (batch.isEmpty()) {
                return;
            }
            batches.increment();
            var view = queries.snapshot(key.campaign,batch.keySet());
            batch.forEach((owner,items) -> {
                var record = view.records().get(owner);
                for (var item : items) {
                    if (item.deadline-System.nanoTime() <= 0) {
                        item.reply.completeExceptionally(unknown());
                    } else if (record != null) {
                        item.reply.complete(new Result(200,record));
                    } else {
                        item.reply.completeExceptionally(reason(view));
                    }
                }
            });
        }

        Problem reason(MarketingQueries.Snapshot view) {
            if (view.epoch()!=key.epoch) {
                return unavailable();
            }
            return switch (view.state()) {
                case "STOPPED","ENDED" -> new Problem(409,"ENDED");
                case "SCHEDULED" -> new Problem(409,"NOT_STARTED");
                case "LIVE" -> view.left()==0 ? new Problem(409,"SOLD_OUT") : unknown();
                default -> unavailable();
            };
        }
    }

    @Override
    public void close() {
        List<Pending> pending;
        synchronized (this) {
            closed = true;
            pending = groups.values().stream().flatMap(g -> g.pending.stream()).toList();
        }
        timer.shutdownNow();
        readers.shutdownNow();
        for (var item : pending) {
            item.reply.completeExceptionally(unknown());
        }
    }
}
