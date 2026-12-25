package io.fluxcore.reliable;

import java.util.UUID;
import org.apache.rocketmq.client.ClientConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 为每个新建的 RocketMQ 客户端分配独立实例名，保留通道与角色前缀。
 *
 * <p>类型：class；源文件：MqClientIdentity.java</p>
 * <p>创建时间：2026-12-25 13:24:46</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
public final class MqClientIdentity {
    private static final Logger LOG = LoggerFactory.getLogger(MqClientIdentity.class);

    private MqClientIdentity() {}

    /** 仅在构造后、启动前调用一次，断线重连沿用该身份。 */
    public static void assign(ClientConfig client, String channelRole) {
        String instance = channelRole + "_" + UUID.randomUUID();
        client.setInstanceName(instance);
        LOG.info("RocketMQ 客户端实例 instance={}", instance);
    }
}
