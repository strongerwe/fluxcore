package io.fluxcore.gateway;

import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.TraceId;
import io.fluxcore.web.WebContract;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * 验证网关的响应与追踪隔离。
 *
 * <p>类型：class；源文件：WebContractTest.java</p>
 * <p>创建时间：2026-12-18 10:44:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Import(WebContractTest.Sample.class)
class WebContractTest extends WebContract {
    @RestController
    static class Sample {
        @GetMapping("/sample")
        Mono<ApiResponse<Integer>> sample(@RequestParam int input) {
            if (input < 0) {
                throw new IllegalStateException("private-detail");
            }
            return Mono.deferContextual(ctx -> Mono.just(ApiResponse.success(input, ctx.get(TraceId.KEY))));
        }
    }
}
