package io.fluxcore.auth;

import io.fluxcore.mvc.MvcTraceFilter;
import io.fluxcore.web.ApiExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * 启动认证授权中心。
 *
 * <p>类型：class；源文件：AuthApplication.java</p>
 * <p>创建时间：2026-12-18 10:34:36</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, MvcTraceFilter.class})
public class AuthApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthApplication.class, args);
    }
}
