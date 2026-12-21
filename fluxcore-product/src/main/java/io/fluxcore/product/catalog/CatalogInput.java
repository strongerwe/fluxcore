package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

import static io.fluxcore.product.catalog.CatalogProblem.*;

/**
 * 按商品契约校验输入，保留字符串标识并生成与字段顺序无关的规格键。
 *
 * <p>类型：class；源文件：CatalogInput.java</p>
 * <p>创建时间：2026-12-18 17:22:37</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
final class CatalogInput {
    record Label(String code, String name, boolean enabled, long version) {}
    record Change(String name, String code, long category, long brand, long version, List<Variant> variants) {}
    record Variant(String id, String code, Map<String, String> specs, long priceCent, boolean enabled) {}
    record Status(String target, long version) {}
    record Query(int page, int size, String keyword, String code) {
        public long getOffset() { return (long) (page - 1) * size; }
    }

    static Query query(Map<String, String[]> args, boolean mall) {
        var allowed = mall ? Set.of("page", "size", "keyword") : Set.of("page", "size", "keyword", "code");
        args.forEach((k, v) -> require(allowed.contains(k) && v.length == 1));
        long page = args.containsKey("page") ? id(args.get("page")[0]) : 1;
        long size = args.containsKey("size") ? id(args.get("size")[0]) : 20;
        require(page <= Integer.MAX_VALUE && size <= 50);
        String keyword = args.containsKey("keyword") ? normalize(args.get("keyword")[0], 64) : null;
        String code = args.containsKey("code") ? code(args.get("code")[0]) : null;
        return new Query((int) page, (int) size, keyword, code);
    }

    static long id(String text) {
        require(text != null && text.matches("[1-9][0-9]{0,18}"));
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private static String normalize(String text, int max) {
        require(text != null && text.codePoints().noneMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.SURROGATE));
        String value = Normalizer.normalize(text.strip(), Normalizer.Form.NFC);
        require(!value.isEmpty() && value.codePointCount(0, value.length()) <= max);
        return value;
    }

    private static String code(String text) {
        require(text != null && text.matches("[A-Z0-9_-]{2,32}"));
        return text;
    }

    private static void fields(JsonNode obj, String... keys) {
        require(obj != null && obj.isObject() && obj.size() == keys.length);
        for (String key : keys) {
            require(obj.hasNonNull(key));
        }
    }

    private static long number(JsonNode n, long min, long max) {
        require(n.isIntegralNumber() && n.canConvertToLong() && n.longValue() >= min && n.longValue() <= max);
        return n.longValue();
    }

    private static long version(JsonNode body) {
        return number(body.get("version"), 0, 9007199254740991L);
    }

    private static boolean enabled(JsonNode body) {
        require(body.get("enabled").isBoolean());
        return body.get("enabled").booleanValue();
    }

    static Label label(JsonNode body, boolean create) {
        if (create) {
            fields(body, "name", "code");
        } else {
            fields(body, "name", "enabled", "version");
        }
        return new Label(create ? code(body.get("code").textValue()) : null,
                normalize(body.get("name").textValue(), 64), create || enabled(body), create ? 0 : version(body));
    }

    static Status status(JsonNode body) {
        fields(body, "version", "status");
        String target = body.get("status").textValue();
        require("ONLINE".equals(target) || "OFFLINE".equals(target));
        return new Status(target, version(body));
    }

    static Change change(JsonNode body, boolean create) {
        fields(body, "name", "categoryId", "brandId", "skus", create ? "code" : "version");
        var skus = body.get("skus");
        require(skus.isArray() && !skus.isEmpty() && skus.size() <= 100);
        var variants = new ArrayList<Variant>();
        var ids = new HashSet<String>();
        var codes = new HashSet<String>();
        var combinations = new HashSet<Map<String, String>>();
        for (var sku : skus) {
            String id = null;
            if (!create && sku.has("id")) {
                fields(sku, "id", "code", "specs", "priceCent", "enabled");
                id = Long.toString(id(sku.get("id").textValue()));
                require(ids.add(id));
            } else {
                fields(sku, "code", "specs", "priceCent", "enabled");
            }
            String code = code(sku.get("code").textValue());
            require(codes.add(code));
            var specs = sku.get("specs");
            require(specs.isObject() && specs.size() <= 3);
            var map = new LinkedHashMap<String, String>();
            specs.fields().forEachRemaining(e -> require(map.putIfAbsent(normalize(e.getKey(), 16),
                    normalize(e.getValue().textValue(), 32)) == null));
            require(combinations.add(map));
            require(variants.isEmpty() || variants.getFirst().specs().keySet().equals(map.keySet()));
            variants.add(new Variant(id, code, Map.copyOf(map),
                    number(sku.get("priceCent"), 1, 999999999), enabled(sku)));
        }
        return new Change(normalize(body.get("name").textValue(), 120),
                create ? code(body.get("code").textValue()) : null,
                id(body.get("categoryId").textValue()), id(body.get("brandId").textValue()),
                create ? 0 : version(body), List.copyOf(variants));
    }

    static byte[] specKey(Map<String, String> specs) {
        var out = new ByteArrayOutputStream();
        specs.keySet().stream().sorted((a, b) -> Arrays.compareUnsigned(
                a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8))).forEach(key -> {
            for (String part : List.of(key, specs.get(key))) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                out.write(bytes.length >>> 8);
                out.write(bytes.length);
                out.writeBytes(bytes);
            }
        });
        return out.toByteArray();
    }
}
