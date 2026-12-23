package io.fluxcore.reliable;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 以本机受限账号访问搜索索引并限制每次请求的等待时间。
 *
 * <p>类型：class；源文件：SearchHttp.java</p>
 * <p>创建时间：2026-12-23 14:09:42</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
public final class SearchHttp {
    private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofMillis(400)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String auth;

    public SearchHttp(String user, String password) {
        auth = "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    public JsonNode call(String method, String path, Object body, long deadline) {
        try {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new IllegalStateException("Search deadline");
            }
            var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:9200/" + path))
                    .timeout(Duration.ofNanos(remaining)).header("Authorization", auth)
                    .header("Content-Type", "application/json")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
            var res = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 409 && method.equals("PUT")) {
                return null;
            }
            if (res.statusCode() / 100 != 2) {
                throw new IllegalStateException("Search HTTP " + res.statusCode());
            }
            var data = json.readTree(res.body());
            if (data.path("timed_out").asBoolean() || data.path("_shards").path("failed").asInt() != 0) {
                throw new IllegalStateException("Partial search response");
            }
            return data;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
