package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.reliable.ReliableChannel;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.*;
import java.util.function.Consumer;

/**
 * 调度领取消息投递并在发放事务成功后确认消费。
 *
 * <p>类型：class；源文件：GrantTransport.java</p>
 * <p>创建时间：2026-12-21 12:03:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Configuration(proxyBeanMethods=false)
@Profile("marketing-local")
@EnableScheduling
class GrantTransport implements AutoCloseable {
    private final ReliableChannel channel;

    GrantTransport(Campaigns c, Claims claims, ObjectMapper json, Environment env) throws Exception {
        channel = channel(c,json,env,ReliableChannel.Lane.GRANT,claims::grant);
    }

    static ReliableChannel channel(Campaigns c,ObjectMapper json,Environment env,ReliableChannel.Lane lane,
                                   Consumer<JsonNode> consume) throws Exception {
        return new ReliableChannel(c.db,c.tx,lane,env.getProperty("fluxcore.mq.prefix","fc"),
                env.getProperty("fluxcore.mq.port",Integer.class,9876),
                env.getRequiredProperty("fluxcore.mq.key"),env.getRequiredProperty("fluxcore.mq.secret"),bytes -> {
            try {
                consume.accept(json.readTree(bytes));
            } catch (java.io.IOException e) {
                throw new IllegalArgumentException("消息格式错误",e);
            }
        });
    }

    @Scheduled(fixedDelay=300)
    void publish() {
        channel.publish();
    }

    @Override
    public void close() {
        channel.close();
    }
}
