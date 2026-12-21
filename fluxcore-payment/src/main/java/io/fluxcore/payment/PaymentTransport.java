package io.fluxcore.payment;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.reliable.ReliableChannel;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

/**
 * 订阅支付命令并投递模拟到账及关闭结果。
 *
 * <p>类型：class；源文件：PaymentTransport.java</p>
 * <p>创建时间：2026-12-21 10:00:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Configuration(proxyBeanMethods = false)
@Profile("payment-local")
@EnableScheduling
class PaymentTransport implements AutoCloseable {
    private final ReliableChannel channel;

    PaymentTransport(JdbcTemplate db, com.fasterxml.jackson.databind.ObjectMapper json, TransactionTemplate tx, PaymentBook messages, Environment env) throws Exception {
        if (!"127.0.0.1".equals(env.getProperty("server.address")) || env.matchesProfiles("prod", "production")) {
            throw new IllegalStateException("模拟支付仅限本机");
        }
        channel = new ReliableChannel(db, tx, ReliableChannel.Lane.PAYMENT, env.getProperty("fluxcore.mq.prefix", "fc"),
                env.getProperty("fluxcore.mq.port", Integer.class, 9876),
                env.getRequiredProperty("fluxcore.mq.key"), env.getRequiredProperty("fluxcore.mq.secret"),
                bytes -> {
                    try {
                        messages.accept(json.readTree(bytes));
                    } catch (java.io.IOException ex) {
                        throw new IllegalArgumentException(ex);
                    }
                });
    }

    @Scheduled(fixedDelay = 300)
    void publish() {
        channel.publish();
    }

    @Override
    public void close() {
        channel.close();
    }
}
