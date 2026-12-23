package io.fluxcore.marketing;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import java.util.*;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import java.sql.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import static io.fluxcore.marketing.Campaigns.*;

/**
 * 按访问端和本人范围分页读取活动、领取与权益。
 *
 * <p>类型：class；源文件：MarketingQueries.java</p>
 * <p>创建时间：2026-12-21 12:01:52</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Service
@Profile("marketing-local")
class MarketingQueries {
    private final JdbcTemplate db;
    private static final String CLAIMS = """
            SELECT x.*,c.title,c.kind,b.id benefit_id FROM claim x JOIN campaign c ON c.id=x.campaign_id
            LEFT JOIN benefit b ON b.claim_id=x.id WHERE x.customer_id=?
            """;
    private static final String BENEFITS = """
            SELECT x.*,c.title,c.product_id,c.sku_id,c.sale_cent,c.threshold_cent,c.reduction_cent,c.use_until,
            UTC_TIMESTAMP(6) sample FROM benefit x JOIN campaign c ON c.id=x.campaign_id WHERE x.customer_id=?
            """;

    MarketingQueries(JdbcTemplate db) {
        this.db = db;
    }

    private Map<String,Object> personal(ResultSet rs, boolean claim) throws SQLException {
        var m = new HashMap<String,Object>();
        m.put("campaignId",rs.getString("campaign_id"));
        m.put("title",rs.getString("title"));
        m.put("kind",rs.getString("kind"));
        m.put("state",rs.getString("state"));
        if (claim) {
            m.put("claimId",rs.getString("id"));
            m.put("benefitId",rs.getString("benefit_id"));
            m.put("reason",rs.getString("reason"));
            m.put("acceptedAt",at(rs,"accepted_at"));
        } else {
            m.put("benefitId",rs.getString("id"));
            m.put("rule",rule(rs));
            m.put("ruleVersion",rs.getString("rule_version"));
            m.put("issuedAt",at(rs,"issued_at"));
            m.put("expiresAt",at(rs,"expires_at"));
            m.put("orderNo",rs.getString("holder_order_no"));
            if ("AVAILABLE".equals(m.get("state")) && !at(rs,"sample").isBefore(at(rs,"expires_at"))) {
                m.put("state","EXPIRED");
            }
        }
        return m;
    }

    record Snapshot(long epoch, String state, int left, Map<Long,Object> records) {
        String outcome() {
            return switch (state) {
                case "ENDED", "STOPPED" -> "ENDED";
                case "LIVE" -> left == 0 ? "SOLD_OUT" : "UNCONFIRMED";
                case "SCHEDULED" -> "UNCONFIRMED";
                default -> throw new Problem(503,"MARKETING_UNAVAILABLE");
            };
        }
    }

    // 同一条语句读取活动余量和本人记录，避免两次查询间发生提交。
    Snapshot snapshot(String key, Set<Long> owners) {
        if (owners.isEmpty() || owners.size() > 200) {
            throw new IllegalArgumentException("Invalid batch size");
        }
        var args = new ArrayList<Object>(owners);
        args.add(key);
        var sql = """
                SELECT c.epoch,c.stage,c.gate,c.start_at,c.end_at,UTC_TIMESTAMP(6) sample,
                       c.quota-c.queued-c.issued remaining,c.kind,c.title,x.id,x.customer_id,
                       x.campaign_id,x.state,x.reason,x.accepted_at,b.id benefit_id
                FROM campaign c LEFT JOIN claim x ON x.campaign_id=c.id AND x.customer_id IN (%s)
                LEFT JOIN benefit b ON b.claim_id=x.id
                WHERE c.id=? AND c.kind='FLASH' AND c.stage<>'DRAFT'
                """.formatted(String.join(",",Collections.nCopies(owners.size(),"?")));
        return db.query(sql,rs -> {
            if (!rs.next()) {
                throw new Problem(404,"NOT_FOUND");
            }
            var records = new HashMap<Long,Object>();
            var snapshot = new Snapshot(rs.getLong("epoch"),status(rs),rs.getInt("remaining"),records);
            do {
                if (rs.getString("id") != null) {
                    records.put(rs.getLong("customer_id"),personal(rs,true));
                }
            } while (rs.next());
            return snapshot;
        },args.toArray());
    }

    Object feedback(long owner,String key) {
        var view = snapshot(key,Set.of(owner));
        var record = view.records().get(owner);
        return record == null ? Map.of("outcome",view.outcome()) : Map.of("outcome","RECORDED","claim",record);
    }

    Object claim(long owner, String key) {
        return db.query(CLAIMS+" AND x.campaign_id=?",(rs,n) -> personal(rs,true),owner,key).stream().findFirst().orElse(null);
    }

    Object benefit(long owner, String key) {
        return one(db.query(BENEFITS+" AND x.id=?",(rs,n) -> personal(rs,false),owner,key));
    }

    record Page(List<Map<String,Object>> items,String nextCursor) {}

    Page list(boolean mall, long owner, String resource, String kind, String sku, String cursor) {
        boolean campaigns = resource.equals("campaigns"), claims = resource.equals("claims");
        require(kind == null ? !campaigns : !claims && Set.of("FLASH","COUPON").contains(kind));
        require(sku == null || campaigns && mall && "FLASH".equals(kind));
        boolean ascending = campaigns && mall;
        String time = campaigns ? (mall ? "end_at" : "created_at") : claims ? "accepted_at" : "issued_at";
        var args = new ArrayList<Object>();
        String sql;
        if (campaigns) {
            sql = "SELECT x.*,UTC_TIMESTAMP(6) sample FROM campaign x WHERE x.kind=?";
            args.add(kind);
            if (mall) {
                sql += " AND x.stage='PUBLISHED' AND x.end_at>UTC_TIMESTAMP(6)";
            }
            if (sku != null) {
                sql += " AND x.sku_id=?";
                args.add(positive(sku));
            }
        } else {
            sql = claims ? CLAIMS : BENEFITS;
            args.add(owner);
            if (kind != null) {
                sql += " AND x.kind=?";
                args.add(kind);
            }
        }
        String scope = resource+"-"+mall+"-"+kind+"-"+sku+"|";
        if (cursor != null) {
            require(cursor.length() <= 256);
            try {
                var raw = new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.US_ASCII);
                require(raw.startsWith(scope));
                var parts = raw.substring(scope.length()).split("[|]",-1);
                require(parts.length == 2);
                var when = utc(Instant.parse(parts[0]));
                String op = ascending ? ">" : "<";
                sql += " AND (x."+time+op+"? OR (x."+time+"=? AND x.id"+op+"?))";
                Collections.addAll(args,when,when,id(parts[1]));
            } catch (DateTimeException | IllegalArgumentException e) {
                throw new Problem(400,"INVALID_ARGUMENT");
            }
        }
        String sort = ascending ? " ASC" : " DESC";
        String[] next = new String[1];
        var rows = db.query(sql+" ORDER BY x."+time+sort+",x.id"+sort+" LIMIT 21",(rs,n) -> {
            if (n == 19) {
                String raw = scope+at(rs,time)+"|"+rs.getString("id");
                next[0] = Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.US_ASCII));
            }
            return campaigns ? view(rs,mall) : personal(rs,claims);
        },args.toArray());
        return rows.size() > 20 ? new Page(rows.subList(0,20),next[0]) : new Page(rows,null);
    }
}
