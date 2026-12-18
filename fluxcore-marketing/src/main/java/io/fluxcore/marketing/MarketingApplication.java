package io.fluxcore.marketing;

import io.fluxcore.mvc.MvcTraceFilter;
import io.fluxcore.web.ApiExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * 启动营销服务。
 *
 * <p>类型：class；源文件：MarketingApplication.java</p>
 * <p>创建时间：2026-12-18 10:34:36</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, MvcTraceFilter.class})
public class MarketingApplication {

    public static void main(String[] args) {
        SpringApplication.run(MarketingApplication.class, args);
    }
}
