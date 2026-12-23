package io.fluxcore.marketing;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.*;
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
    record Window(String key,String kind,long epoch,String state,int left,Instant start,Instant end,Instant now) {
        List<String> keys() {
            String base = "mk:{"+key+"}:"+epoch+":";
            return List.of(base+"quota",base+"owners",base+"pending");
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
    private static final DefaultRedisScript<Long> HEALTH = new DefaultRedisScript<>("""
        if redis.call('EXISTS',unpack(KEYS))~=3 then return 0 end
        local pending=redis.call('ZCARD',KEYS[3])-1
        if redis.call('ZCOUNT',KEYS[3],1,ARGV[1])>0 then return 0 end
        if pending==0 and (redis.call('GET',KEYS[1])~=ARGV[2] or redis.call('HLEN',KEYS[2])-1~=tonumber(ARGV[3])) then return 0 end
        return 1
        """,Long.class);

    private final Campaigns c;
    private final StringRedisTemplate redis;

    ClaimGate(Campaigns c, StringRedisTemplate redis) {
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
        } catch (org.springframework.dao.DataAccessException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("准入待核对 campaign={} epoch={}",w.key,w.epoch);
        }
    }

    @Scheduled(fixedDelay=3000)
    void refresh() {
        for (String key : c.db.queryForList("SELECT id FROM campaign WHERE stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6)",String.class)) {
            rebuild(key);
        }
    }

    void rebuild(String key) {
        var before = window(key,false);
        if (Set.of("LIVE","SCHEDULED").contains(before.state)) {
            int consumed = c.db.queryForObject("SELECT queued+issued FROM campaign WHERE id=?",Integer.class,key);
            if (redis.execute(HEALTH,before.keys(),""+before.now.minusSeconds(30).toEpochMilli(),""+before.left,""+consumed) == 1) {
                return;
            }
            var check = window(key,false);
            if (check.left != before.left) {
                return;
            }
        }
        int updated = c.db.update("""
            UPDATE campaign SET gate='REBUILDING',epoch=epoch+1,updated_at=UTC_TIMESTAMP(6)
            WHERE id=? AND epoch=? AND stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6)
            AND (gate<>'REBUILDING' OR updated_at<UTC_TIMESTAMP(6)-INTERVAL 30 SECOND)
            """,key,before.epoch);
        if (updated == 0) {
            return;
        }
        var w = window(key,false);
        if (w.epoch != before.epoch+1) {
            return;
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
        c.db.update("""
            UPDATE campaign SET gate='READY' WHERE id=? AND epoch=? AND gate='REBUILDING'
            AND stage='PUBLISHED' AND end_at>UTC_TIMESTAMP(6) AND quota-issued-queued=?
            """,key,w.epoch,w.left);
    }
}
