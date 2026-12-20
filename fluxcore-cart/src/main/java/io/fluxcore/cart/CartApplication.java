package io.fluxcore.cart;

import io.fluxcore.mvc.MvcTraceFilter;
import io.fluxcore.web.ApiExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * 启动购物车服务。
 *
 * <p>类型：class；源文件：CartApplication.java</p>
 * <p>创建时间：2026-12-20 21:12:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@SpringBootApplication
@Import({ApiExceptionHandler.class, MvcTraceFilter.class})
public class CartApplication {

    public static void main(String[] args) {
        SpringApplication.run(CartApplication.class, args);
    }
}
