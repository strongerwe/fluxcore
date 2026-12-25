package io.fluxcore.reliable;

import java.util.HashSet;
import java.util.List;
import org.apache.rocketmq.client.ClientConfig;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证同机同组客户端的实例隔离、身份稳定性和组名兼容性。
 *
 * <p>类型：class；源文件：MqClientIdentityTest.java</p>
 * <p>创建时间：2026-12-25 13:24:46</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
class MqClientIdentityTest {
    @Test
    void independentClientsKeepTheirGroupsOnTheSameHost() {
        var identities = new HashSet<String>();
        for (String channel : List.of("inventory_order", "order_stock", "order_payment", "payment_order",
                "marketing_grant", "marketing_order", "order_benefit", "product_search", "order_search")) {
            boolean search = channel.endsWith("_search");
            String topic = "fc_" + channel + "_v1";
            String group = search || channel.equals("marketing_grant") ? topic + "_c" : topic;
            String publisher = search ? topic + "_p" : group + "_producer";
            for (int replica = 0; replica < 2; replica++) {
                var producer = new DefaultMQProducer(publisher);
                var consumer = new DefaultMQPushConsumer(group);
                assertTrue(identities.add(identity(producer, search ? topic + "_publisher" : group + "_sender")));
                assertTrue(identities.add(identity(consumer, search ? topic + "_worker" : group + "_receiver")));
                assertEquals(publisher, producer.getProducerGroup());
                assertEquals(group, consumer.getConsumerGroup());
            }
        }
        assertEquals(36, identities.size());
    }

    private String identity(ClientConfig client, String prefix) {
        client.setClientIP("127.0.0.1");
        MqClientIdentity.assign(client, prefix);
        String id = client.buildMQClientId();
        assertTrue(client.getInstanceName().startsWith(prefix + "_"));
        assertTrue(id.contains(client.getInstanceName()));
        assertEquals(id, client.buildMQClientId());
        return id;
    }
}
