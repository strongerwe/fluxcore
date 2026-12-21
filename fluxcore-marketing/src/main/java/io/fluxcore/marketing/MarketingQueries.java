package io.fluxcore.marketing;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import java.util.*;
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
                throw new io.fluxcore.mall.PrivateEndpoint.Problem(400,"INVALID_ARGUMENT");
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
