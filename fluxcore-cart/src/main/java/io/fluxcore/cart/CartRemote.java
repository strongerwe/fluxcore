package io.fluxcore.cart;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminTokens;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static io.fluxcore.security.AdminTokens.*;

/**
 * 复核商城主体并限时读取公开商品，消费者凭据仅发给固定的本人接口。
 *
 * <p>类型：class；源文件：CartRemote.java</p>
 * <p>创建时间：2026-12-20 21:12:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Component
@Profile("cart-local")
final class CartRemote implements AutoCloseable {
    record Buyer(long id, Runnable check) {}
    record Offer(String state, String name, JsonNode specs, Integer priceCent) {}
    static final Offer UNKNOWN = new Offer("UNKNOWN",null,null,null);
    static final Offer INVALID = new Offer("INVALID",null,null,null);
    private final ObjectMapper json;
    private final AdminTokens verifier = new AdminTokens(Domain.MALL);
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofMillis(500)).build();
    private final ExecutorService workers = new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(80),new ThreadPoolExecutor.AbortPolicy());

    CartRemote(ObjectMapper json) { this.json = json; }

    Buyer buyer(HttpServletRequest req, String trace) {
        var headers = Collections.list(req.getHeaders("Authorization"));
        if (headers.size()!=1 || !headers.getFirst().regionMatches(true,0,"Bearer ",0,7)) {
            throw invalid();
        }
        String bearer = headers.getFirst();
        var jwt = verifier.verify(bearer.substring(7),trace);
        requireScope(jwt,Domain.MALL);
        String id = jwt.getSubject().substring(Domain.MALL.prefix.length());
        var request = target(18082,"me",trace).header("Authorization",bearer).build();
        Runnable check = () -> {
            var profile = fetch(request,true);
            if (!id.equals(profile.path("id").textValue())) {
                throw unavailable();
            }
        };
        check.run();
        return new Buyer(Long.parseLong(id),check);
    }

    private HttpRequest.Builder target(int port,String path,String trace) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/mall/"+path))
                .header(TraceId.HEADER,trace).timeout(Duration.ofMillis(500)).GET();
    }

    private JsonNode fetch(HttpRequest request, boolean identity) {
        var future = http.sendAsync(request,HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = future.get(500,TimeUnit.MILLISECONDS);
            if (identity && response.statusCode()==401) {
                throw invalid();
            }
            if (identity && response.statusCode()==403) {
                throw new OAuth2AuthenticationException("access_denied");
            }
            if (!identity && response.statusCode()==404) {
                return null;
            }
            if (response.statusCode()!=200) {
                throw unavailable();
            }
            var envelope = json.readTree(response.body());
            if (envelope==null || !"OK".equals(envelope.path("code").textValue())) {
                throw unavailable();
            }
            return envelope.path("data");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException | TimeoutException | java.io.IOException e) {
            throw unavailable();
        } finally {
            if (!future.isDone()) {
                future.cancel(true);
            }
        }
    }

    static Offer offer(JsonNode detail,long product,long sku) {
        if (detail==null) {
            return INVALID;
        }
        var skus = detail.path("skus");
        if (!Long.toString(product).equals(detail.path("id").textValue()) || !skus.isArray()
                || !detail.path("name").isTextual()) {
            return UNKNOWN;
        }
        for (var item : skus) {
            if (!item.path("id").isTextual()) {
                return UNKNOWN;
            }
            if (!Long.toString(sku).equals(item.path("id").textValue())) {
                continue;
            }
            var price = item.path("priceCent");
            var specs = item.path("specs");
            if (!price.isIntegralNumber() || !price.canConvertToInt() || price.intValue()<1
                    || price.intValue()>999999999 || !specs.isObject()) {
                return UNKNOWN;
            }
            for (var value : specs) {
                if (!value.isTextual()) {
                    return UNKNOWN;
                }
            }
            return new Offer("ACTIVE",detail.get("name").textValue(),specs,price.intValue());
        }
        return INVALID;
    }

    Map<Long,Offer> offers(List<CartStore.Item> rows,String trace) {
        var queries = new LinkedHashMap<Long,Future<JsonNode>>();
        long until = System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        try {
            for (var row : rows) {
                if (queries.containsKey(row.product())) {
                    continue;
                }
                var request = target(18083,"products/"+row.product(),trace).build();
                try { queries.put(row.product(),workers.submit(() -> fetch(request,false))); }
                catch (RejectedExecutionException busy) { queries.put(row.product(),null); }
            }
            var result = new HashMap<Long,Offer>();
            for (var row : rows) {
                var job = queries.get(row.product());
                Offer current = UNKNOWN;
                if (job != null) {
                    try {
                        var detail = job.get(Math.max(0,until-System.nanoTime()),TimeUnit.NANOSECONDS);
                        current = offer(detail,row.product(),row.sku());
                    } catch (ExecutionException | TimeoutException failure) {
                        // 单款查询失败时保留购物意向，禁止以失效或零元代替未知价格。
                        current = UNKNOWN;
                    }
                }
                result.put(row.sku(),current);
            }
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } finally {
            for (var job : queries.values()) {
                if (job!=null && !job.isDone()) {
                    job.cancel(true);
                }
            }
        }
    }

    @Override
    public void close() {
        workers.shutdownNow();
        http.close();
        verifier.close();
    }
}
