package io.fluxcore.marketing;

import io.fluxcore.mvc.MvcTraceFilter;
import io.fluxcore.web.ApiExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 启动营销服务。
 *
 * <p>类型：class；源文件：MarketingApplication.java</p>
 * <p>创建时间：2026-12-18 10:34:36</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, MvcTraceFilter.class})
public class MarketingApplication {

    // 营销账号只访问本服务的键，无须读取 Redis 全局运行信息。
    @Bean
    @Profile("marketing-local")
    HealthIndicator redisHealthIndicator(StringRedisTemplate redis) {
        return () -> {
            String reply = redis.execute((org.springframework.data.redis.core.RedisCallback<String>) connection -> connection.ping());
            return "PONG".equals(reply) ? Health.up().build() : Health.down().build();
        };
    }

    public static void main(String[] args) {
        SpringApplication.run(MarketingApplication.class, args);
    }
}
