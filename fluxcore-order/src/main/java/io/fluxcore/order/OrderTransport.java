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
 * 连接订单服务的库存回执订阅和命令投递。
 *
 * <p>类型：class；源文件：OrderTransport.java</p>
 * <p>创建时间：2026-12-20 21:49:20</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Configuration(proxyBeanMethods=false)
@Profile("order-local")
@EnableScheduling
class OrderTransport implements AutoCloseable {
    private final ReliableChannel channel;
    OrderTransport(JdbcTemplate db,OrderStore store,TransactionTemplate tx,OrderMessages messages,Environment env) throws Exception {
        channel=new ReliableChannel(db,tx,false,env.getProperty("fluxcore.mq.prefix","fc"),
                env.getProperty("fluxcore.mq.port",Integer.class,9876),
                env.getRequiredProperty("fluxcore.mq.key"),env.getRequiredProperty("fluxcore.mq.secret"),
                bytes->{
                    var body=new String(bytes,StandardCharsets.UTF_8);
                    var event=store.decode(body,JsonNode.class);
                    try {
                        messages.accept(event);
                    } catch(IllegalArgumentException | org.springframework.dao.EmptyResultDataAccessException error) {
                        io.fluxcore.reliable.MessageConflict.record(db,body,event.path("eventId").asText(),
                                event.path("aggregateId").asText(),event.path("traceId").asText(),"STOCK_RESULT_CONFLICT");
                    }
                });
    }
    @Scheduled(fixedDelay=300)
    void publish() { channel.publish(); }
    @Override
    public void close() { channel.close(); }
}
