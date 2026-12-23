package io.fluxcore.search;

import io.fluxcore.reliable.SearchHttp;
import org.apache.rocketmq.acl.common.*;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.*;
import org.apache.rocketmq.client.consumer.rebalance.AllocateMessageQueueAveragely;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 在独立 RocketMQ 上验证搜索投影失败重试、死信隔离及更高版本补发。
 *
 * <p>类型：class；源文件：ProjectionRecoveryTest.java</p>
 * <p>创建时间：2026-12-23 14:39:33</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
@EnabledIfEnvironmentVariable(named = "FC_SEARCH_DRILL_SECRET", matches = ".+")
class ProjectionRecoveryTest {
    @Test
    void exhaustThenRecover() throws Exception {
        String topic = "fc_search_drill";
        String group = topic + "_c";
        var hook = new AclClientRPCHook(new SessionCredentials("search_drill", System.getenv("FC_SEARCH_DRILL_SECRET")));
        var sender = new DefaultMQProducer(topic + "_p", hook);
        var consumer = new DefaultMQPushConsumer(group, hook, new AllocateMessageQueueAveragely());
        sender.setNamesrvAddr("127.0.0.1:29876");
        consumer.setNamesrvAddr("127.0.0.1:29876");
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(5);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.subscribe(topic, "*");
        var http = mock(SearchHttp.class);
        var writer = new ProjectionWriter(http, "product", "fc_products_v1");
        var calls = new LinkedBlockingQueue<Integer>();
        var recovered = new CountDownLatch(1);
        when(http.call(eq("PUT"), endsWith("version=8"), any(), anyLong()))
                .thenThrow(new IllegalStateException("ES unavailable"));
        when(http.call(eq("PUT"), endsWith("version=9"), any(), anyLong()))
                .thenReturn(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode());
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            var message = messages.getFirst();
            try {
                writer.accept(message.getBody());
                recovered.countDown();
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            } catch (Exception failure) {
                calls.add(message.getReconsumeTimes());
                context.setDelayLevelWhenNextConsume(1);
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        });
        String event = """
                {"eventId":"12345678-1234-1234-1234-123456789012","schemaVersion":1,"revision":8,
                "payload":{"id":"3","name":"耳机","brandId":"2","categoryId":"1","visible":0,"minPriceCent":100}}
                """;
        try {
            consumer.start();
            sender.start();
            sender.send(new Message(topic, event.getBytes(StandardCharsets.UTF_8)));
            for (int i = 0; i <= 5; i++) {
                assertEquals(i, calls.poll(25, TimeUnit.SECONDS));
            }
            String repaired = event.replace("789012", "789013").replace(":8,", ":9,");
            sender.send(new Message(topic, repaired.getBytes(StandardCharsets.UTF_8)));
            assertTrue(recovered.await(15, TimeUnit.SECONDS));
            assertNull(calls.poll(3, TimeUnit.SECONDS));
            verify(http, times(6)).call(eq("PUT"), endsWith("version=8"), any(), anyLong());
            verify(http).call(eq("PUT"), endsWith("version=9"), any(), anyLong());
        } finally {
            sender.shutdown();
            consumer.shutdown();
        }
    }
}
