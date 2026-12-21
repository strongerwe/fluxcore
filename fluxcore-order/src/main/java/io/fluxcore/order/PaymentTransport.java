package io.fluxcore.order;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.reliable.ReliableChannel;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

/**
 * 隔离订单的支付命令发布与支付结果订阅。
 *
 * <p>类型：class；源文件：PaymentTransport.java</p>
 * <p>创建时间：2026-12-21 09:59:23</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Configuration(proxyBeanMethods = false)
@Profile("order-local & payment-local")
@EnableScheduling
class PaymentTransport implements AutoCloseable {
    private final ReliableChannel channel;

    PaymentTransport(JdbcTemplate db, OrderStore store, TransactionTemplate tx, TradeFlow messages, Environment env) throws Exception {
        channel = new ReliableChannel(db, tx, ReliableChannel.Lane.ORDER_PAYMENT, env.getProperty("fluxcore.mq.prefix", "fc"),
                env.getProperty("fluxcore.mq.port", Integer.class, 9876),
                env.getRequiredProperty("fluxcore.mq.key"), env.getRequiredProperty("fluxcore.mq.secret"),
                bytes -> messages.result(store.decode(new String(bytes, StandardCharsets.UTF_8), JsonNode.class)));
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
