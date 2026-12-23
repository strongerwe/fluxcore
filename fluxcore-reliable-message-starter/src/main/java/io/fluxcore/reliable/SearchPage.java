package io.fluxcore.reliable;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.function.Function;

/**
 * 严格解析搜索参数并限制候选窗口和检索耗时。
 *
 * <p>类型：class；源文件：SearchPage.java</p>
 * <p>创建时间：2026-12-23 14:10:29</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
public final class SearchPage {
    private final Map<String,String[]> params;
    private final int page;
    private final int size;
    public final String keyword;
    private final List<Object> filters = new ArrayList<>();

    public SearchPage(Map<String,String[]> params, String... allowed) {
        this.params = params;
        Set<String> keys = new HashSet<>(List.of(allowed));
        keys.addAll(List.of("q","page","size"));
        params.forEach((name,values) -> {
            if (!keys.contains(name) || values.length != 1 || values[0].isBlank() && !name.equals("q")) {
                throw new IllegalArgumentException();
            }
        });
        keyword = get("q","").strip();
        if (keyword.codePointCount(0,keyword.length()) > 64) {
            throw new IllegalArgumentException();
        }
        page = positive("page",1,100);
        size = positive("size",10,20);
    }

    private int positive(String name, int fallback, int max) {
        var raw = get(name,Integer.toString(fallback));
        if (!raw.matches("[1-9][0-9]{0,2}") || Integer.parseInt(raw)>max) {
            throw new IllegalArgumentException();
        }
        return Integer.parseInt(raw);
    }

    public String get(String name, String fallback) {
        return params.containsKey(name) ? params.get(name)[0] : fallback;
    }

    public void filter(String operation, String field, Object value) {
        filters.add(Map.of(operation, Map.of(field,value)));
    }

    public Map<String,Object> fetch(SearchHttp http, String alias, String key, String field, List<?> sort,
                                    Function<Map<String,Long>,Map<String,?>> hydrate) {
        if (http == null) {
            throw new IllegalStateException("Search disabled");
        }
        var bool = new HashMap<String,Object>();
        bool.put("filter",filters);
        if (field != null && !keyword.isEmpty()) {
            String text = keyword.codePointCount(0,keyword.length()) == 1 ? field+".single" : field;
            bool.put("must",Map.of("match_phrase",Map.of(text,keyword)));
            bool.put("should",Map.of("term",Map.of(field+".raw",Map.of("value",keyword,"boost",5))));
        }
        var body = Map.of("from",(page-1)*size, "size",size+1, "_source",List.of(key,"revision"),
                "track_total_hits",false,"query",Map.of("bool",bool),"sort",sort);
        var result = http.call("POST",alias+"/_search",body,System.nanoTime()+800_000_000L);
        var ids = new LinkedHashMap<String,Long>();
        for (JsonNode hit : result.required("hits").required("hits")) {
            var source = hit.required("_source");
            ids.put(source.required(key).asText(),source.required("revision").asLong());
        }
        Map<String,?> verified = ids.isEmpty() ? Map.of() : hydrate.apply(ids);
        var rows = ids.keySet().stream().map(verified::get).filter(Objects::nonNull).toList();
        return Map.of("items",rows.stream().limit(size).toList(),"size",size,"page",page,
                "hasMore",page<100 && rows.size()>size);
    }
}
