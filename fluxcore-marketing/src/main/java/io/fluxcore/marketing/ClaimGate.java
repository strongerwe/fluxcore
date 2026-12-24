package io.fluxcore.marketing;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;
import static io.fluxcore.marketing.Campaigns.*;

/**
 * 执行限流与同代预扣并从活动和领取记录恢复准入数据。
 *
 * <p>类型：class；源文件：ClaimGate.java</p>
 * <p>创建时间：2026-12-21 12:02:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Component
@Profile("marketing-local")
class ClaimGate {
    private static final Logger LOG = LoggerFactory.getLogger(ClaimGate.class);
    private static final int MYSQL_NOWAIT = 3572;

    enum Health { REBUILD, HEALTHY, EARLY }

    private record Counts(int queued, int issued) {}

    record Window(String key,String kind,long epoch,String state,int left,Instant start,Instant end,Instant now) {
        List<String> keys() {
            String base = "mk:{"+key+"}:"+epoch+":";
            return List.of(base+"quota",base+"owners",base+"pending");
        }

        boolean nearEnd() {
            return "FLASH".equals(kind) && "LIVE".equals(state) && left > 0
                    && now.isBefore(end) && !end.isAfter(now.plusSeconds(30));
        }

        void live() {
            switch (state) {
                case "LIVE" -> {}
                case "DRAFT" -> throw new Problem(404,"NOT_FOUND");
                case "PREPARING" -> throw new Problem(503,"MARKETING_UNAVAILABLE");
                case "SCHEDULED" -> throw new Problem(409,"NOT_STARTED");
                default -> throw new Problem(409,"ENDED");
            }
        }
    }

    private static final DefaultRedisScript<Long> LIMIT = new DefaultRedisScript<>("""
        local n=redis.call('INCR',KEYS[1])
        if n==1 then redis.call('PEXPIRE',KEYS[1],1000) end
        return n
        """,Long.class);
    private static final DefaultRedisScript<Long> TAKE = new DefaultRedisScript<>("""
        if redis.call('EXISTS',unpack(KEYS))~=3 then return -2 end
        if tonumber(ARGV[3])<tonumber(ARGV[4]) or tonumber(ARGV[3])>=tonumber(ARGV[5]) then return -2 end
        if redis.call('HEXISTS',KEYS[2],ARGV[1])==1 then return -1 end
        if tonumber(redis.call('GET',KEYS[1]))<=0 then return 0 end
        redis.call('DECR',KEYS[1])
        redis.call('HSET',KEYS[2],ARGV[1],ARGV[2])
        redis.call('ZADD',KEYS[3],ARGV[3],ARGV[2])
        return 1
        """,Long.class);
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
        if redis.call('GET',KEYS[1]) and redis.call('HGET',KEYS[2],ARGV[1])==ARGV[2]
          and redis.call('ZREM',KEYS[3],ARGV[2])==1 then
          if ARGV[3]=='refund' then
            redis.call('HDEL',KEYS[2],ARGV[1])
            redis.call('INCR',KEYS[1])
          end
          return 1
        end
        return 0
        """,Long.class);
    // 0 按普通规则重建，1 健康，2 提前核对。分数为 0 的占位符不计入真实预扣。
    private static final DefaultRedisScript<Long> HEALTH = new DefaultRedisScript<>("""
        if redis.call('EXISTS',unpack(KEYS))~=3 then return 0 end
        local pending=redis.call('ZCARD',KEYS[3])-1
        if redis.call('ZCOUNT',KEYS[3],1,ARGV[1])>0 then return 0 end
        if pending==0 and (redis.call('GET',KEYS[1])~=ARGV[2] or redis.call('HLEN',KEYS[2])-1~=tonumber(ARGV[3])) then return 0 end
        if ARGV[4]~='' and pending>0 and redis.call('GET',KEYS[1])=='0'
          and redis.call('ZCOUNT',KEYS[3],1,ARGV[4])==pending then return 2 end
        return 1
        """,Long.class);

    private final Campaigns c;
    private final StringRedisTemplate redis;

    private final boolean earlyRecovery;
    private final LongAdder candidates = new LongAdder();
    private final LongAdder lockBusy = new LongAdder();
    private final LongAdder skipped = new LongAdder();
    private final LongAdder switched = new LongAdder();
    private final LongAdder published = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAccumulator maxRecoveryMs = new LongAccumulator(Long::max, 0);
    private final LongAccumulator maxIntervalMs = new LongAccumulator(Long::max, 0);
    private long lastScan;

    ClaimGate(Campaigns c, StringRedisTemplate redis) {
        this(c, redis, false);
    }

    @Autowired
    ClaimGate(Campaigns c, StringRedisTemplate redis,
              @Value("${fluxcore.marketing.flash-early-recovery.enabled:false}") boolean earlyRecovery) {
        this.earlyRecovery = earlyRecovery;
        this.c = c;
        this.redis = redis;
    }

    Window window(String key, boolean lock) {
        return one(c.db.query("SELECT *,UTC_TIMESTAMP(6) sample FROM campaign WHERE id=?"+(lock ? " FOR UPDATE" : ""),
                (rs,n) -> new Window(key,rs.getString("kind"),rs.getLong("epoch"),status(rs),rs.getInt("quota")-rs.getInt("issued")-rs.getInt("queued"),
                        at(rs,"start_at"),at(rs,"end_at"),at(rs,"sample")),key));
    }

    private void limit(String key, int ceiling) {
        if (redis.execute(LIMIT,List.of("mk:limit:"+key)) > ceiling) {
            throw new Problem(429,"RATE_LIMITED");
        }
    }

    long take(Window w,long owner,String ip,String token) {
        w.live();
        limit("ip:"+ip,50);
        limit(w.key+":"+owner,2);
        return redis.execute(TAKE,w.keys(),""+owner,token,""+w.now.toEpochMilli(),""+w.start.toEpochMilli(),""+w.end.toEpochMilli());
    }

    void finish(Window w,long owner,String token,boolean refund) {
        try {
            redis.execute(FINISH,w.keys(),""+owner,token,refund ? "refund" : "commit");
        } catch (DataAccessException e) {
            LOG.warn("准入待核对 campaign={} epoch={}",w.key,w.epoch);
        }
    }

    @Scheduled(fixedDelay = 3000)
    void refresh() {
        long now = System.nanoTime();
        if (lastScan != 0) {
            maxIntervalMs.accumulate(TimeUnit.NANOSECONDS.toMillis(now - lastScan));
        }
        lastScan = now;
        for (String key : c.db.queryForList("SELECT id FROM campaign WHERE stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6)", String.class)) {
            try {
                rebuild(key);
            } catch (RuntimeException error) {
                failures.increment();
                LOG.warn("准入重建失败 campaign={} cause={}", key, error.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    void report() {
        if (earlyRecovery) {
            LOG.info("秒杀提前核对 candidates={} lockBusy={} skipped={} switched={} published={} scanFailures={} maxRecoveryMs={} maxIntervalMs={}",
                    candidates.sumThenReset(), lockBusy.sumThenReset(), skipped.sumThenReset(),
                    switched.sumThenReset(), published.sumThenReset(), failures.sumThenReset(),
                    maxRecoveryMs.getThenReset(), maxIntervalMs.getThenReset());
        }
    }

    Health health(Window w, int consumed) {
        String cutoff = earlyRecovery && w.nearEnd() ? Long.toString(w.now.minusSeconds(5).toEpochMilli()) : "";
        long result = redis.execute(HEALTH, w.keys(), Long.toString(w.now.minusSeconds(30).toEpochMilli()),
                Integer.toString(w.left), Integer.toString(consumed), cutoff);
        return switch (Math.toIntExact(result)) {
            case 0 -> Health.REBUILD;
            case 1 -> Health.HEALTHY;
            case 2 -> Health.EARLY;
            default -> throw new IllegalStateException("未知准入检查结果");
        };
    }

    void rebuild(String key) {
        var before = window(key, false);
        if (Set.of("LIVE", "SCHEDULED").contains(before.state)) {
            var counts = one(c.db.query("SELECT queued,issued FROM campaign WHERE id=?",
                    (rs, row) -> new Counts(rs.getInt(1), rs.getInt(2)), key));
            var health = health(before, counts.queued + counts.issued);
            if (health == Health.HEALTHY) {
                return;
            }
            if (health == Health.EARLY) {
                recoverEarly(before, counts);
                return;
            }
            if (window(key, false).left != before.left) {
                return;
            }
        }
        int updated = c.db.update("""
            UPDATE campaign SET gate='REBUILDING',epoch=epoch+1,updated_at=UTC_TIMESTAMP(6)
            WHERE id=? AND epoch=? AND stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6)
            AND (gate<>'REBUILDING' OR updated_at<UTC_TIMESTAMP(6)-INTERVAL 30 SECOND)
            """,key,before.epoch);
        if (updated == 1 && !publish(before)) {
            LOG.warn("准入重建未开放 campaign={} epoch={}", key, before.epoch + 1);
        }
    }

    private void recoverEarly(Window before, Counts counts) {
        candidates.increment();
        long start = System.nanoTime();
        try {
            if (!trySwitch(before)) {
                return;
            }
            switched.increment();
            if (publish(before)) {
                published.increment();
            } else {
                skipped.increment();
                LOG.warn("提前重建未开放 campaign={} epoch={}", before.key, before.epoch + 1);
            }
        } finally {
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            maxRecoveryMs.accumulate(elapsed);
            LOG.info("提前核对 campaign={} epoch={} remainingMs={} queued={} issued={} left={} elapsedMs={}",
                    before.key, before.epoch, Duration.between(before.now, before.end).toMillis(),
                    counts.queued, counts.issued, before.left, elapsed);
        }
    }

    // 复用受理事务的活动行锁。切代提交成功后才能在事务外构建新键。
    private boolean trySwitch(Window before) {
        try {
            return Boolean.TRUE.equals(c.tx.execute(tx -> {
                c.db.queryForObject("SELECT epoch FROM campaign WHERE id=? FOR UPDATE NOWAIT", Long.class, before.key);
                int updated = c.db.update("""
                        UPDATE campaign SET gate='REBUILDING',epoch=epoch+1,updated_at=UTC_TIMESTAMP(6)
                        WHERE id=? AND epoch=? AND gate='READY' AND kind='FLASH' AND stage='PUBLISHED'
                          AND start_at<=UTC_TIMESTAMP(6) AND end_at>UTC_TIMESTAMP(6)
                          AND end_at<=UTC_TIMESTAMP(6)+INTERVAL 30 SECOND AND quota>queued+issued
                        """, before.key, before.epoch);
                if (updated != 1) {
                    skipped.increment();
                }
                return updated == 1;
            }));
        } catch (DataAccessException error) {
            if (error.getMostSpecificCause() instanceof SQLException sql && sql.getErrorCode() == MYSQL_NOWAIT) {
                lockBusy.increment();
                return false;
            }
            throw error;
        }
    }

    private boolean publish(Window before) {
        String key = before.key;
        var w = window(key, false);
        if (w.epoch != before.epoch + 1 || !"PREPARING".equals(w.state)) {
            return false;
        }
        var keys = w.keys();
        var expiry = w.end.plus(Duration.ofDays(1));
        redis.opsForValue().set(keys.get(0),""+w.left,Duration.between(w.now,expiry));
        redis.opsForHash().put(keys.get(1),"_","_");
        redis.expireAt(keys.get(1),expiry);
        redis.opsForZSet().add(keys.get(2),"_",0);
        redis.expireAt(keys.get(2),expiry);
        var owners = new HashMap<String,String>();
        c.db.query("SELECT customer_id,token FROM claim WHERE campaign_id=?",rs -> {
            owners.put(rs.getString(1),rs.getString(2));
            if (owners.size() == 500) {
                redis.opsForHash().putAll(keys.get(1),owners);
                owners.clear();
            }
        },key);
        if (!owners.isEmpty()) {
            redis.opsForHash().putAll(keys.get(1),owners);
        }
        return c.db.update("""
            UPDATE campaign SET gate='READY' WHERE id=? AND epoch=? AND gate='REBUILDING'
            AND stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6) AND quota-issued-queued=?
            """,key,w.epoch,w.left) == 1;
    }
}
