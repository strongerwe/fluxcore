package io.fluxcore.discovery;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;

import java.util.Properties;
import java.util.Set;

/**
 * 按实际监听端口向本机 Nacos 注册后台临时实例并在关闭时注销。
 *
 * <p>类型：class；源文件：LocalDiscovery.java</p>
 * <p>创建时间：2026-12-18 15:18:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local & discovery")
@PropertySource("file:${FLUXCORE_DISCOVERY_SETTINGS}")
public class LocalDiscovery implements AutoCloseable {
    public static final String GROUP = "FLUXCORE_LOCAL";
    private final String service;
    private final NamingService naming;
    private Instance registration;

    public LocalDiscovery(@Value("${spring.application.name}") String service,
                          @Value("${server.address}") String address,
                          @Value("${fluxcore.discovery.username}") String username,
                          @Value("${fluxcore.discovery.password}") String password) throws Exception {
        if (!Set.of("fluxcore-gateway", "fluxcore-user").contains(service)
                || !"127.0.0.1".equals(address) || username.isBlank() || password.isBlank()) {
            throw new IllegalStateException("本机服务发现配置无效");
        }
        this.service = service;
        var properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, "127.0.0.1:8848");
        properties.setProperty(PropertyKeyConst.USERNAME, username);
        properties.setProperty(PropertyKeyConst.PASSWORD, password);
        naming = NamingFactory.createNamingService(properties);
    }

    @Bean(destroyMethod = "")
    NamingService localNaming() {
        return naming;
    }

    @EventListener
    public void ready(ApplicationReadyEvent event) throws Exception {
        var context = (WebServerApplicationContext) event.getApplicationContext();
        var instance = new Instance();
        instance.setIp("127.0.0.1");
        instance.setPort(context.getWebServer().getPort());
        instance.setEphemeral(true);
        naming.registerInstance(service, GROUP, instance);
        registration = instance;
    }

    @Override
    public void close() throws Exception {
        try {
            if (registration != null) {
                naming.deregisterInstance(service, GROUP, registration);
            }
        } finally {
            naming.shutDown();
        }
    }
}
