package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/**
 * 管理活动规则与版本并记录员工操作回执。
 *
 * <p>类型：class；源文件：Campaigns.java</p>
 * <p>创建时间：2026-12-21 12:00:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Service
@Profile("marketing-local")
class Campaigns implements AutoCloseable {
    final JdbcTemplate db;
    final TransactionTemplate tx;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER).build();

    Campaigns(JdbcTemplate db, TransactionTemplate tx, ObjectMapper json) {
        this.db = db;
        this.tx = tx;
        this.json = json;
    }

    static void require(boolean valid) {
        if (!valid) {
            throw new Problem(400, "INVALID_ARGUMENT");
        }
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    static String id(String value) {
        require(value != null && value.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"));
        return value;
    }

    static long positive(String value) {
        require(value != null && value.matches("[1-9][0-9]{0,18}"));
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new Problem(400, "INVALID_ARGUMENT");
        }
    }

    static int count(JsonNode value, int max) {
        require(value.isIntegralNumber() && value.canConvertToInt() && value.asInt() > 0 && value.asInt() <= max);
        return value.asInt();
    }

    static Instant instant(JsonNode node) {
        try {
            var time = Instant.parse(node.asText());
            require(time.getNano() % 1000 == 0 && time.getEpochSecond() >= 0 && time.getEpochSecond() < 253402300800L);
            return time;
        } catch (DateTimeException e) {
            throw new Problem(400, "INVALID_ARGUMENT");
        }
    }

    record Draft(String kind, String title, int quota, Instant start, Instant end, Long product,
                 Long sku, Integer sale, Integer threshold, Integer reduction, Instant until) {
        static Draft parse(JsonNode b) {
            var k = b.path("kind").asText();
            var title = b.path("title").textValue();
            var start = instant(b.path("startAt"));
            var end = instant(b.path("endAt"));
            var quota = count(b.path("quota"), 100000);
            var rule = b.path("rule");
            require(start.isBefore(end) && title != null && !title.isBlank() && title.codePointCount(0,title.length()) <= 60
                    && title.codePoints().noneMatch(Character::isISOControl) && rule.isObject() && rule.size() == 3);
            if (k.equals("FLASH")) {
                return new Draft(k,title,quota,start,end,positive(rule.path("productId").textValue()),
                        positive(rule.path("skuId").textValue()),count(rule.path("saleCent"),999999999),null,null,null);
            }
            var until = instant(rule.path("useUntil"));
            require(k.equals("COUPON") && until.isAfter(end));
            int threshold = count(rule.path("thresholdCent"),999999999);
            return new Draft(k,title,quota,start,end,null,null,null,threshold,count(rule.path("reductionCent"),threshold),until);
        }
    }

    static Instant at(ResultSet row, String key) throws SQLException {
        var value = row.getObject(key, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    static LocalDateTime utc(Instant time) {
        return time == null ? null : LocalDateTime.ofInstant(time, ZoneOffset.UTC);
    }

    static Map<String,Object> rule(ResultSet rs) throws SQLException {
        if ("FLASH".equals(rs.getString("kind"))) {
            return Map.of("productId",rs.getString("product_id"),"skuId",rs.getString("sku_id"),"saleCent",rs.getInt("sale_cent"));
        }
        return Map.of("thresholdCent",rs.getInt("threshold_cent"),"reductionCent",rs.getInt("reduction_cent"),"useUntil",at(rs,"use_until"));
    }

    static String status(ResultSet rs) throws SQLException {
        if (!"PUBLISHED".equals(rs.getString("stage"))) {
            return rs.getString("stage");
        }
        var now = at(rs,"sample");
        if (!now.isBefore(at(rs,"end_at"))) {
            return "ENDED";
        }
        if (!"READY".equals(rs.getString("gate"))) {
            return "PREPARING";
        }
        return now.isBefore(at(rs,"start_at")) ? "SCHEDULED" : "LIVE";
    }

    static Map<String,Object> view(ResultSet rs, boolean mall) throws SQLException {
        var data = new HashMap<String,Object>();
        data.put("campaignId",rs.getString("id"));
        data.put("kind",rs.getString("kind"));
        data.put("title",rs.getString("title"));
        data.put("startAt",at(rs,"start_at"));
        data.put("endAt",at(rs,"end_at"));
        data.put("rule",rule(rs));
        data.put("status",status(rs));
        int quota = rs.getInt("quota");
        if (mall) {
            data.put("available",quota > rs.getInt("queued") + rs.getInt("issued"));
        } else {
            data.put("quota",quota);
            data.put("version",rs.getString("version"));
        }
        return data;
    }

    static <T> T one(List<T> rows) {
        if (rows.isEmpty()) {
            throw new Problem(404,"NOT_FOUND");
        }
        return rows.getFirst();
    }

    Map<String,Object> get(String id, boolean mall, boolean lock) {
        return one(db.query("SELECT *,UTC_TIMESTAMP(6) sample FROM campaign WHERE id=?"
                        + (mall ? " AND stage<>'DRAFT'" : "") + (lock ? " FOR UPDATE" : ""),
                (rs,n) -> view(rs,mall),id));
    }

    Object progress(String id) {
        return one(db.query("""
            SELECT quota,queued,issued,UTC_TIMESTAMP(6) sample,
            (SELECT COUNT(*) FROM claim WHERE campaign_id=c.id AND state='FAILED') failed,
            (SELECT MIN(accepted_at) FROM claim WHERE campaign_id=c.id AND state='QUEUED') oldest
            FROM campaign c WHERE id=?
            """,(rs,n) -> {
            var data = new HashMap<String,Object>();
            for (var key : List.of("quota","queued","issued","failed")) {
                data.put(key,rs.getInt(key));
            }
            data.put("remaining",rs.getInt("quota")-rs.getInt("queued")-rs.getInt("issued"));
            data.put("oldestQueuedAt",at(rs,"oldest"));
            data.put("sampledAt",at(rs,"sample"));
            return data;
        },id));
    }

    record Receipt(String requestId, String campaignId, String version, String action) {}
    record Result(int status, Object data) {}

    Receipt receipt(long staff, String request, String expected) {
        return db.query("SELECT * FROM operation_receipt WHERE staff_id=? AND request_id=?", (rs,n) -> {
            if (expected != null && !expected.equals(rs.getString("request_hash"))) {
                throw new Problem(409,"REQUEST_CONFLICT");
            }
            return new Receipt(request,rs.getString("campaign_id"),rs.getString("result_version"),rs.getString("action"));
        },staff,request).stream().findFirst().orElse(null);
    }

    private JsonNode fetch(int port, String path, String trace) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/mall/products/"+path))
                .timeout(Duration.ofSeconds(2)).header("X-Trace-Id",trace).build();
        try {
            var response = http.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 404) {
                throw new Problem(409,"UNAVAILABLE_SKU");
            }
            if (response.statusCode() == 200) {
                var body = json.readTree(response.body());
                if (body != null && "OK".equals(body.path("code").asText())) {
                    return body.path("data");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException e) {
            throw new Problem(503,"DEPENDENCY_UNAVAILABLE");
        }
        throw new Problem(503,"DEPENDENCY_UNAVAILABLE");
    }

    private void validateFlash(Map<String,Object> campaign, String trace) {
        var rule = json.valueToTree(campaign.get("rule"));
        String product = rule.path("productId").asText(), sku = rule.path("skuId").asText();
        var item = fetch(18083,product,trace);
        if (!product.equals(item.path("id").asText()) || item.path("skus").valueStream().noneMatch(s ->
                sku.equals(s.path("id").asText()) && s.path("priceCent").isIntegralNumber()
                && s.path("priceCent").asLong() > rule.path("saleCent").asInt())
                || !"IN_STOCK".equals(fetch(18084,product+"/skus/"+sku+"/availability",trace).path("status").asText())) {
            throw new Problem(409,"UNAVAILABLE_SKU");
        }
    }

    private static String digest(String action, String target, JsonNode b) {
        try {
            var mapper = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            var bytes = mapper.writeValueAsBytes(List.of(action,String.valueOf(target),mapper.convertValue(b,Map.class)));
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException | java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    Result save(long staff, String action, String target, JsonNode b, String trace, Runnable verify) {
        String request = id(b.path("requestId").textValue());
        String hash = digest(action,target,b);
        var previous = receipt(staff,request,hash);
        if (previous != null) {
            return new Result(200,previous);
        }
        boolean create = action.equals("CREATE"), edit = action.equals("EDIT");
        require(b.size() == (create ? 7 : edit ? 8 : 2));
        long version = create ? 0 : positive(b.path("version").textValue());
        var draft = create || edit ? Draft.parse(b) : null;
        String key = create ? uuid() : target;
        if (action.equals("PUBLISH")) {
            var current = get(key,false,false);
            if ("FLASH".equals(current.get("kind")) && Long.toString(version).equals(current.get("version"))) {
                validateFlash(current,trace);
            }
        }
        try {
            return tx.execute(transaction -> {
                var current = create ? null : get(key,false,true);
                verify.run();
                var replay = receipt(staff,request,hash);
                if (replay != null) {
                    return new Result(200,replay);
                }
                if (!create && (!Long.toString(version).equals(current.get("version"))
                        || (edit && !draft.kind.equals(current.get("kind"))))) {
                    throw new Problem(409,"VERSION_CONFLICT");
                }
                int rows;
                if (create) {
                    rows = db.update("""
                        INSERT INTO campaign(id,kind,title,quota,start_at,end_at,product_id,sku_id,sale_cent,
                        threshold_cent,reduction_cent,use_until,creator_id,editor_id,stage,created_at,updated_at)
                        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                        """,key,draft.kind,draft.title,draft.quota,utc(draft.start),utc(draft.end),draft.product,
                            draft.sku,draft.sale,draft.threshold,draft.reduction,utc(draft.until),staff,staff);
                } else if (edit) {
                    rows = db.update("""
                        UPDATE campaign SET title=?,quota=?,start_at=?,end_at=?,product_id=?,sku_id=?,sale_cent=?,
                        threshold_cent=?,reduction_cent=?,use_until=?,editor_id=?,updated_at=UTC_TIMESTAMP(6),version=version+1
                        WHERE id=? AND stage='DRAFT' AND version=?
                        """,draft.title,draft.quota,utc(draft.start),utc(draft.end),draft.product,draft.sku,draft.sale,
                            draft.threshold,draft.reduction,utc(draft.until),staff,key,version);
                } else {
                    boolean publish = action.equals("PUBLISH");
                    require(publish || action.equals("STOP"));
                    String change = publish ? "stage='PUBLISHED',rule_version=version+1,published_at=UTC_TIMESTAMP(6)"
                            : "stage='STOPPED',stopped_at=UTC_TIMESTAMP(6)";
                    rows = db.update("UPDATE campaign SET "+change+",editor_id=?,updated_at=UTC_TIMESTAMP(6),version=version+1"
                            +" WHERE id=? AND stage=? AND version=? AND end_at>UTC_TIMESTAMP(6)"
                            +(publish ? " AND start_at>UTC_TIMESTAMP(6)" : ""),
                            staff,key,publish ? "DRAFT" : "PUBLISHED",version);
                }
                if (rows != 1) {
                    throw new Problem(409,"VERSION_CONFLICT");
                }
                db.update("""
                    INSERT INTO operation_receipt(staff_id,request_id,action,campaign_id,request_hash,result_version,trace_id,created_at)
                    VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(6))
                    """,staff,request,action,key,hash,version+1,trace);
                return new Result(create ? 201 : 200,new Receipt(request,key,Long.toString(version+1),action));
            });
        } catch (DuplicateKeyException e) {
            var replay = receipt(staff,request,hash);
            if (replay == null) {
                throw e;
            }
            return new Result(200,replay);
        }
    }

    @Override
    public void close() {
        http.close();
    }
}
