package io.fluxcore.search;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.fluxcore.reliable.SearchHttp;
import java.util.*;

/**
 * 校验投影快照并以外部版本条件写入单个或多个搜索索引。
 *
 * <p>类型：class；源文件：ProjectionWriter.java</p>
 * <p>创建时间：2026-12-23 14:10:04</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
final class ProjectionWriter {
    private final ObjectMapper json = new ObjectMapper().enable(DeserializationFeature.USE_LONG_FOR_INTS);
    private final SearchHttp http;
    private final boolean product;
    private final List<String> targets;

    ProjectionWriter(SearchHttp http, String domain, String names) {
        this.http = http;
        product = domain.equals("product");
        targets = List.of(names.split(",", -1));
        for (String name : targets) {
            if (!name.matches("fc_" + domain + "s_v[0-9]+")) {
                throw new IllegalArgumentException("Invalid index");
            }
        }
    }

    ObjectNode document(byte[] bytes) throws Exception {
        var event = json.readTree(bytes);
        var data = (ObjectNode) event.required("payload");
        UUID.fromString(event.required("eventId").asText());
        var fields = product ? Set.of("id","name","categoryId","brandId","visible","minPriceCent")
                : Set.of("orderNo","ownerId","status","names","createdAt");
        if (event.path("schemaVersion").asInt() != 1 || !event.path("revision").isIntegralNumber()
                || event.path("revision").longValue() <= 0 || data.size() != fields.size()
                || !fields.stream().allMatch(data::hasNonNull)) {
            throw new IllegalArgumentException("Invalid snapshot");
        }
        if (product) {
            if (!data.path("id").asText().matches("[1-9][0-9]*") || !Set.of("0","1").contains(data.path("visible").asText())) {
                throw new IllegalArgumentException("Invalid product");
            }
            data.put("visible", data.path("visible").asInt() == 1);
        } else if (!data.path("orderNo").asText().matches("FC[A-F0-9]{32}") ||
                !data.path("ownerId").asText().matches("[1-9][0-9]*") || !data.path("names").isArray()) {
            throw new IllegalArgumentException("Invalid order");
        }
        return data.put("revision", event.path("revision").asLong());
    }

    void accept(byte[] bytes) throws Exception {
        var data = document(bytes);
        String id = data.get(product ? "id" : "orderNo").asText();
        long revision = data.get("revision").asLong();
        long deadline = System.nanoTime() + 4_000_000_000L;
        for (String index : targets) {
            String path = index + "/_doc/" + id;
            if (http.call("PUT", path + "?version_type=external&version=" + revision, data, deadline) == null) {
                var stored = json.readTree(http.call("GET", path, null, deadline).required("_source").toString());
                long current = stored.path("revision").asLong();
                if (current < revision || (current == revision && !stored.equals(data))) {
                    throw new IllegalStateException("Conflicting snapshot");
                }
            }
        }
    }
}
