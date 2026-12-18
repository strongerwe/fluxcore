package io.fluxcore.gateway;

import io.fluxcore.web.ApiExceptionHandler;
import io.fluxcore.discovery.LocalDiscovery;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * 启动基于 WebFlux 的 API 网关。
 *
 * <p>类型：class；源文件：GatewayApplication.java</p>
 * <p>创建时间：2026-12-18 10:34:36</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, LocalDiscovery.class})
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
