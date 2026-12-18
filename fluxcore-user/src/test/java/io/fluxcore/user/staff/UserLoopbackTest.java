package io.fluxcore.user.staff;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过本机 HTTP 端口验证内部服务身份与员工主体边界。
 *
 * <p>类型：class；源文件：UserLoopbackTest.java</p>
 * <p>创建时间：2026-12-18 13:00:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("staff-local")
@EnabledIfEnvironmentVariable(named = "FLUXCORE_USER_SETTINGS", matches = ".+")
class UserLoopbackTest {
    @Test
    void verifyLoopbackHttp(@LocalServerPort int port) throws Exception {
        Path dir = Path.of(System.getenv("FLUXCORE_USER_SETTINGS")).getParent();
        String endpoint = "http://127.0.0.1:" + port + "/internal/staff/session-check";
        String key = Files.readString(dir.resolve("auth-to-user.password")).strip();
        String credential = Base64.getEncoder().encodeToString(("fluxcore-auth:" + key).getBytes());
        var request = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sub\":\"customer:1\",\"sessionVersion\":0}"));
        assertTrue(java.net.InetAddress.getByName("127.0.0.1").isLoopbackAddress());
        assertTrue(java.net.InetAddress.getByName("[::1]").isLoopbackAddress());
        try (var http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()) {
            var body = HttpResponse.BodyHandlers.ofString();
            assertEquals(401, http.send(request.build(), body).statusCode());
            var response = http.send(request.header("Authorization", "Basic " + credential).build(), body);
            assertEquals(200, response.statusCode());
            assertEquals("{\"active\":false}", response.body());
        }
    }
}
