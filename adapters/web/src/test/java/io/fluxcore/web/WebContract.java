package io.fluxcore.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.TraceId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过真实HTTP请求验证两种运行栈的响应、异常与并发追踪契约。
 *
 * <p>类型：class；源文件：WebContract.java</p>
 * <p>创建时间：2026-12-18 10:46:10</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@ExtendWith(OutputCaptureExtension.class)
public abstract class WebContract {
    @LocalServerPort
    private int port;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    protected void keepsTraceInLogAndResponse(CapturedOutput output) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var first = call(client, "/sample?input=1", "sample-abc", 200);
            assertEquals("OK", first.path("code").asText());
            assertEquals(1, first.path("data").asInt());
            assertTrue(output.getOut().contains("traceId=sample-abc"));
            var next = call(client, "/sample?input=1", null, 200);
            assertNotEquals("sample-abc", next.path("traceId").asText());
        }
    }

    @Test
    protected void replacesInvalidTrace() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var request = request("/sample?input=1").header(TraceId.HEADER, "invalid trace").build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            var id = response.headers().firstValue(TraceId.HEADER).orElseThrow();
            assertTrue(id.matches("[A-Za-z0-9_-]{1,64}"));
            assertEquals(id, json.readTree(response.body()).path("traceId").asText());
        }
    }

    @Test
    protected void isolatesParallelRequests(CapturedOutput output) throws Exception {
        try (var client = HttpClient.newHttpClient(); var pool = Executors.newFixedThreadPool(4)) {
            var calls = IntStream.range(0, 12).mapToObj(i -> pool.submit(() ->
                    call(client, "/sample?input=1", "parallel-" + i + "-id", 200))).toList();
            for (var call : calls) {
                String id = call.get().get("traceId").asText();
                assertTrue(output.getOut().contains("traceId=" + id));
            }
        }
    }

    @Test
    protected void returnsSafeErrors() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            for (String input : List.of("oops", "-1")) {
                boolean bad = input.equals("oops");
                var body = call(client, "/sample?input=" + input, "error", bad ? 400 : 500);
                assertEquals(bad ? "INVALID_ARGUMENT" : "INTERNAL_ERROR", body.get("code").asText());
                assertEquals(bad ? "请求参数错误" : "服务内部错误", body.get("message").asText());
                assertTrue(body.get("data").isNull());
            }
        }
    }

    @Test
    protected void preservesActuatorResponse() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request("/actuator/health").build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertEquals(json.readTree("{\"status\":\"UP\"}"), json.readTree(response.body()));
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
    }

    private JsonNode call(HttpClient client, String path, String id, int status) throws Exception {
        var request = request(path);
        if (id != null) {
            request.header(TraceId.HEADER, id);
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode());
        var body = json.readTree(response.body());
        assertEquals(4, body.size());
        var trace = body.get("traceId").asText();
        assertEquals(List.of(trace), response.headers().allValues(TraceId.HEADER));
        if (id != null) {
            assertEquals(id, trace);
        }
        return body;
    }
}
