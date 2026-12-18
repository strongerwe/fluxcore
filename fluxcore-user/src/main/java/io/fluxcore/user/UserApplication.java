package io.fluxcore.user;

import io.fluxcore.mvc.MvcTraceFilter;
import io.fluxcore.web.ApiExceptionHandler;
import io.fluxcore.discovery.LocalDiscovery;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * 启动用户服务。
 *
 * <p>类型：class；源文件：UserApplication.java</p>
 * <p>创建时间：2026-12-18 10:34:36</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, MvcTraceFilter.class, LocalDiscovery.class})
public class UserApplication {

    public static void main(String[] args) {
        SpringApplication.run(UserApplication.class, args);
    }
}
