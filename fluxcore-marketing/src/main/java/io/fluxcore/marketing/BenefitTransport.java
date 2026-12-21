package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.reliable.ReliableChannel;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 消费订单权益命令并投递锁定、释放和核销结果。
 *
 * <p>类型：class；源文件：BenefitTransport.java</p>
 * <p>创建时间：2026-12-21 12:06:59</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Configuration(proxyBeanMethods=false)
@Profile("marketing-local")
class BenefitTransport implements AutoCloseable {
    private final ReliableChannel channel;

    BenefitTransport(Campaigns c,BenefitCommands commands,ObjectMapper json,Environment env) throws Exception {
        channel = GrantTransport.channel(c,json,env,ReliableChannel.Lane.MARKETING,commands::receive);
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
