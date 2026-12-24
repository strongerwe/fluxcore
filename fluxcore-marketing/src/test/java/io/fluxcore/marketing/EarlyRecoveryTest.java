package io.fluxcore.marketing;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.marketing.ClaimGate.Window;
import java.time.Instant;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static io.fluxcore.marketing.Campaigns.uuid;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证临近结束时预扣恢复的时间边界、行锁竞争和旧代次隔离。
 *
 * <p>类型：class；源文件：EarlyRecoveryTest.java</p>
 * <p>创建时间：2026-12-24 19:19:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-24
 */
class EarlyRecoveryTest {
    private Window sample(String kind, int left, long millis) {
        Instant now = Instant.parse("2026-12-24T10:00:00Z");
        return new Window("id", kind, 1, "LIVE", left, now.minusSeconds(60), now.plusMillis(millis), now);
    }

    @Test
    void eligibilityIsLimitedToLiveFlashWithPersistentCapacity() {
        assertTrue(sample("FLASH", 1, 30_000).nearEnd());
        assertTrue(sample("FLASH", 1, 18_000).nearEnd());
        assertFalse(sample("FLASH", 1, 31_000).nearEnd());
        assertTrue(sample("FLASH", 1, 4_000).nearEnd());
        assertFalse(sample("FLASH", 1, 30_001).nearEnd());
        assertFalse(sample("FLASH", 1, 0).nearEnd());
        assertFalse(sample("FLASH", 0, 18_000).nearEnd());
        assertFalse(sample("COUPON", 1, 18_000).nearEnd());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "FLUXCORE_MARKETING_TEST", matches = "isolated")
    void fenceLateOwnerWithoutStealingFromLockedTransaction() throws Exception {
        var fixture = new CampaignsTest();
        var props = CampaignsTest.settings();
        var config = new RedisStandaloneConfiguration("127.0.0.1",
                Integer.parseInt(props.getProperty("spring.data.redis.port")));
        assertNotEquals(6379, config.getPort());
        config.setPassword(props.getProperty("spring.data.redis.password"));
        var factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        try (var c = fixture.service(); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var redis = new StringRedisTemplate(factory);
            var first = new ClaimGate(c, redis, true);
            var second = new ClaimGate(c, redis, true);
            var key = uuid();
            c.db.update("""
                    INSERT INTO campaign(id,kind,title,stage,start_at,end_at,quota,rule_version,creator_id,
                      editor_id,created_at,updated_at,published_at,product_id,sku_id,sale_cent)
                    VALUES (?,'FLASH','短场恢复','PUBLISHED',UTC_TIMESTAMP()-INTERVAL 1 MINUTE,
                      UTC_TIMESTAMP()+INTERVAL 25 SECOND,1,2,1,1,NOW(),NOW(),NOW(),21,31,15900)
                    """, key);
            first.rebuild(key);
            Window w = first.window(key, false);
            String pending = w.keys().get(2);
            String token = uuid();
            assertEquals(1, first.take(w, 71, key, token));
            var scores = redis.opsForZSet();
            long now = w.now().toEpochMilli();
            scores.add(pending, token, now - 4999);
            assertEquals(ClaimGate.Health.HEALTHY, first.health(w, 0));
            scores.add(pending, token, now - 5000);
            assertEquals(ClaimGate.Health.EARLY, first.health(w, 0));
            scores.add(pending, token, now - 5001);
            assertEquals(ClaimGate.Health.EARLY, first.health(w, 0));
            var coupon = new Window(key, "COUPON", w.epoch(), "LIVE", 1, w.start(), w.end(), w.now());
            assertEquals(ClaimGate.Health.HEALTHY, first.health(coupon, 0));
            scores.add(pending, "fresh", now);
            assertEquals(ClaimGate.Health.HEALTHY, first.health(w, 0));
            scores.remove(pending, "fresh");
            assertEquals(ClaimGate.Health.EARLY, first.health(w, 0));
            new ClaimGate(c, redis).rebuild(key);
            assertEquals(w.epoch(), first.window(key, false).epoch());

            var locked = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var holder = pool.submit(() -> c.tx.executeWithoutResult(tx -> {
                first.window(key, true);
                locked.countDown();
                try {
                    assertTrue(release.await(12, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                tx.setRollbackOnly();
            }));
            try {
                assertTrue(locked.await(3, TimeUnit.SECONDS));
                // 保持真实活动行锁超过预扣保护期。
                TimeUnit.MILLISECONDS.sleep(5100);
                pool.submit(() -> second.rebuild(key)).get(2, TimeUnit.SECONDS);
                assertEquals(w.epoch(), first.window(key, false).epoch());
            } finally {
                release.countDown();
            }
            holder.get();
            var a = pool.submit(() -> first.rebuild(key));
            var b = pool.submit(() -> second.rebuild(key));
            a.get();
            b.get();
            var current = first.window(key, false);
            assertEquals(w.epoch() + 1, current.epoch());
            assertEquals("LIVE", current.state());
            assertEquals("1", redis.opsForValue().get(current.keys().getFirst()));

            // 模拟已预扣但尚未进入数据库事务的原请求。
            var late = new ClaimGate(c, redis) {
                @Override
                Window window(String id, boolean lock) {
                    return lock ? super.window(id, true) : w;
                }

                @Override
                long take(Window old, long owner, String ip, String request) {
                    return 1;
                }
            };
            var queries = new MarketingQueries(c.db);
            var claims = new Claims(c, queries, late, fixture.json.findAndRegisterModules());
            assertEquals(503, assertThrows(Problem.class, () -> claims.submit(71, key, key, uuid())).status);
            assertNull(queries.claim(71, key));
            assertEquals(1, second.take(current, 72, key, uuid()));
            first.finish(w, 71, token, true);
            assertEquals("0", redis.opsForValue().get(current.keys().getFirst()));

            // 缺键进入普通重建。下一代 owners 写入失败时，部分键不得开放。
            redis.delete(current.keys().get(2));
            assertEquals(ClaimGate.Health.REBUILD, first.health(current, 0));
            String broken = "mk:{" + key + "}:" + (current.epoch() + 1) + ":owners";
            redis.opsForValue().set(broken, "wrong-type", java.time.Duration.ofMinutes(1));
            assertThrows(org.springframework.dao.DataAccessException.class, () -> first.rebuild(key));
            var partial = second.window(key, false);
            assertEquals("PREPARING", partial.state());
            assertEquals(503, assertThrows(Problem.class, partial::live).status);
            second.rebuild(key);
            assertEquals(partial.epoch(), second.window(key, false).epoch());
            c.db.update("UPDATE campaign SET updated_at=UTC_TIMESTAMP(6)-INTERVAL 31 SECOND WHERE id=?", key);
            new ClaimGate(c, redis).rebuild(key);
            var recovered = first.window(key, false);
            assertEquals(partial.epoch() + 1, recovered.epoch());
            assertEquals("LIVE", recovered.state());
            assertEquals(ClaimGate.Health.HEALTHY, first.health(recovered, 0));

            c.db.update("UPDATE campaign SET stage='STOPPED',stopped_at=UTC_TIMESTAMP(6) WHERE id=?", key);
            first.rebuild(key);
            assertEquals("STOPPED", first.window(key, false).state());
            assertEquals(recovered.epoch(), first.window(key, false).epoch());
        } finally {
            factory.destroy();
        }
    }
}
