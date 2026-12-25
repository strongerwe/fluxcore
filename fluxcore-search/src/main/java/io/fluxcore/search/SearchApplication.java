package io.fluxcore.search;

import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import io.fluxcore.reliable.SearchHttp;
import io.fluxcore.reliable.MqClientIdentity;
import org.apache.rocketmq.acl.common.*;
import org.apache.rocketmq.client.consumer.*;
import org.apache.rocketmq.client.consumer.listener.*;
import org.apache.rocketmq.client.consumer.rebalance.AllocateMessageQueueAveragely;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import java.util.*;

/**
 * 启动搜索投影进程，按域隔离消费组并关闭消费资源。
 *
 * <p>类型：class；源文件：SearchApplication.java</p>
 * <p>创建时间：2026-12-23 14:10:04</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
@SpringBootApplication
public class SearchApplication {
    public static void main(String[] args) {
        SpringApplication.run(SearchApplication.class, args);
    }

    @Bean
    @Profile("search-local")
    AutoCloseable subscriptions(Environment settings) throws Exception {
        var hook = new AclClientRPCHook(new SessionCredentials(settings.getRequiredProperty("search.key"),
                settings.getRequiredProperty("search.secret")));
        var http = new SearchHttp(settings.getRequiredProperty("search.user"), settings.getRequiredProperty("search.password"));
        List<DefaultMQPushConsumer> consumers = new ArrayList<>();
        try {
            for (String domain : List.of("product", "order")) {
                String topic = "fc_" + domain + "_search_v1";
                var writer = new ProjectionWriter(http, domain, settings.getRequiredProperty("search." + domain + ".targets"));
                var consumer = new DefaultMQPushConsumer(topic + "_c", hook, new AllocateMessageQueueAveragely());
                consumers.add(consumer);
                consumer.setNamesrvAddr("127.0.0.1:9876");
                MqClientIdentity.assign(consumer, topic + "_worker");
                consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
                consumer.setMaxReconsumeTimes(5);
                consumer.setConsumeMessageBatchMaxSize(1);
                consumer.setConsumeThreadMin(2);
                consumer.setConsumeThreadMax(4);
                consumer.subscribe(topic, "*");
                consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
                    for (var message : messages) {
                        try {
                            writer.accept(message.getBody());
                        } catch (Exception e) {
                            org.slf4j.LoggerFactory.getLogger(SearchApplication.class).error(
                                    "topic={} event={} attempt={} error={}", topic, message.getKeys(),
                                    message.getReconsumeTimes(), e.getClass().getSimpleName());
                            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                        }
                    }
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                });
                consumer.start();
            }
        } catch (Exception e) {
            consumers.forEach(DefaultMQPushConsumer::shutdown);
            throw e;
        }
        return () -> consumers.forEach(DefaultMQPushConsumer::shutdown);
    }
}
