package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.reliable.MessageConflict;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static io.fluxcore.marketing.Campaigns.*;

/**
 * 校验订单权益命令并按原绑定执行锁定、释放与核销。
 *
 * <p>类型：class；源文件：BenefitCommands.java</p>
 * <p>创建时间：2026-12-21 12:06:59</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Service
@Profile("marketing-local")
class BenefitCommands {
    private final Campaigns c;
    private final Claims claims;
    private final ObjectMapper json;

    BenefitCommands(Campaigns c, Claims claims, ObjectMapper json) {
        this.c = c;
        this.claims = claims;
        this.json = json;
    }

    private static void check(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("权益命令不一致");
        }
    }

    void receive(JsonNode e) {
        String cmd = e.path("eventId").asText(),no = e.path("aggregateId").asText(), trace = e.path("traceId").asText();
        try {
            c.tx.executeWithoutResult(tx -> apply(e,cmd,no,trace));
        } catch (IllegalArgumentException | DateTimeException conflict) {
            MessageConflict.record(c.db,e.toString(),cmd,no,trace,"BENEFIT_COMMAND_CONFLICT");
        } catch (DuplicateKeyException race) {
            var matches = c.db.queryForList("SELECT envelope FROM marketing_inbox WHERE event_id=? OR (aggregate_id=? AND event_type=?)",
                    String.class,cmd,no,e.path("eventType").asText());
            if (matches.isEmpty()) {
                throw race;
            }
            if (matches.size()!=1 || !read(matches.getFirst()).equals(e)) {
                MessageConflict.record(c.db,e.toString(),cmd,no,trace,"BENEFIT_DUPLICATE_CONFLICT");
            }
        }
    }

    private JsonNode read(String s) {
        try {
            return json.readTree(s);
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private record Binding(String id,long owner,String hold,String state,long version) {}
    private record Benefit(String kind,String sku,long sale,long threshold,long reduction,String state,String holder,
                           String ruleVersion,Instant expires,long version) {}

    private void apply(JsonNode e,String cmd,String no,String trace) {
        var p = e.path("payload");
        String type = e.path("eventType").asText(), key = p.path("benefitId").asText(), campaign = p.path("campaignId").asText();
        boolean hold = type.equals("HoldBenefit"),release = type.equals("ReleaseBenefit");
        String original = hold ? cmd : p.path("holdCommandId").asText();
        long owner = Long.parseLong(p.path("customerId").asText());
        check((hold || release || type.equals("RedeemBenefit")) && owner>0 && no.matches("FC[A-F0-9]{32}")
                && no.equals(p.path("orderNo").asText()) && trace.matches("[a-zA-Z0-9_-]{1,64}")
                && e.path("schemaVersion").asInt()==1 && e.path("aggregateVersion").asLong()>0);
        for (var value : List.of(cmd,key,campaign,original)) {
            check(UUID.fromString(value).toString().equals(value));
        }
        String body = e.toString();
        c.db.update("""
            INSERT INTO marketing_inbox(event_id,aggregate_id,event_type,command_id,digest,envelope,received_at)
            VALUES(?,?,?,?,SHA2(?,256),?,UTC_TIMESTAMP(6))
            """,cmd,no,type,cmd,body,body);
        if (hold || release) {
            c.db.update("""
                INSERT INTO benefit_binding(order_no,benefit_id,customer_id,hold_command_id,state,version,created_at,updated_at)
                VALUES(?,?,?,?,'RELEASED',0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE order_no=order_no
                """,no,key,owner,original);
        }
        var bindings = c.db.query("SELECT * FROM benefit_binding WHERE order_no=? FOR UPDATE",
                (r,n) -> new Binding(r.getString("benefit_id"),r.getLong("customer_id"),r.getString("hold_command_id"),
                        r.getString("state"),r.getLong("version")),no);
        check(bindings.size()==1);
        var binding = bindings.getFirst();
        check(binding.id.equals(key) && binding.owner==owner && binding.hold.equals(original));
        var benefits = c.db.query("""
            SELECT x.*,c.sku_id,c.sale_cent,c.threshold_cent,c.reduction_cent FROM benefit x
            JOIN campaign c ON x.campaign_id=c.id WHERE x.id=? AND x.customer_id=? AND x.campaign_id=? FOR UPDATE OF x
            """,(r,n) -> new Benefit(r.getString("kind"),r.getString("sku_id"),r.getLong("sale_cent"),
                r.getLong("threshold_cent"),r.getLong("reduction_cent"),r.getString("state"),
                r.getString("holder_order_no"),r.getString("rule_version"),at(r,"expires_at"),r.getLong("version")),key,owner,campaign);
        check(benefits.size()==1);
        var b = benefits.getFirst();
        String result,reason = "OK";
        long lockVersion = 0;
        JsonNode amount = p;
        if (hold) {
            if (binding.version>0) {
                check(binding.state.equals("RELEASED"));
                return;
            }
            check(p.path("ruleVersion").asText().equals(b.ruleVersion));
            validatePrice(p,b);
            var until = Instant.parse(p.path("holdUntil").asText());
            int changed = c.db.update("""
                UPDATE benefit SET state='LOCKED',holder_order_no=?,version=version+1 WHERE id=? AND state='AVAILABLE'
                AND expires_at>UTC_TIMESTAMP(6) AND UTC_TIMESTAMP(6)<?
                """,no,key,utc(until));
            if (changed==1) {
                result = "HELD";
                lockVersion = b.version+1;
            } else {
                result = "REJECTED";
                reason = b.state.equals("AVAILABLE") ? "EXPIRED" : "UNAVAILABLE";
            }
        } else {
            if (binding.version>0) {
                String saved = c.db.queryForObject("SELECT envelope FROM marketing_inbox WHERE event_id=? AND event_type='HoldBenefit'",
                        String.class,original);
                amount = read(saved).path("payload");
            }
            if (binding.state.equals("HELD")) {
                check(b.state.equals("LOCKED") && no.equals(b.holder));
                int changed = c.db.update("""
                    UPDATE benefit SET state=?,holder_order_no=?,version=version+1 WHERE id=? AND holder_order_no=? AND state='LOCKED'
                    """,release ? "AVAILABLE" : "USED",release ? null : no,key,no);
                check(changed==1);
                lockVersion = b.version+1;
            } else {
                check(release && (binding.version==0 || binding.state.equals("REJECTED")));
                reason = binding.version==0 ? "EARLY_RELEASE" : "REJECTED";
            }
            result = release ? "RELEASED" : "REDEEMED";
        }
        check(c.db.update("""
            UPDATE benefit_binding SET state=?,reason=?,version=version+1,updated_at=UTC_TIMESTAMP(6),
            hold_digest=IF(?,SHA2(?,256),hold_digest) WHERE order_no=? AND version=?
            """,result,reason,hold,body,no,binding.version)==1);
        var out = json.createObjectNode().put("orderNo",no).put("benefitId",key).put("customerId",""+owner)
                .put("campaignId",campaign).put("commandId",cmd).put("holdCommandId",original)
                .put("result",result).put("reason",reason).put("lockVersion",lockVersion);
        for (String field : List.of("amountCent","subtotalCent","discountCent")) {
            if (amount.has(field)) {
                out.set(field,amount.get(field));
            }
        }
        String name = "Benefit"+result.charAt(0)+result.substring(1).toLowerCase(Locale.ROOT);
        claims.outbox(new EventEnvelope<>(uuid(),name,no,binding.version+1,Instant.now(),trace,1,out));
    }

    private static void validatePrice(JsonNode p,Benefit b) {
        for (String field : List.of("subtotalCent","discountCent","amountCent")) {
            check(p.path(field).isIntegralNumber() && p.path(field).canConvertToLong() && p.path(field).asLong()>=0);
        }
        long subtotal = p.path("subtotalCent").asLong(), discount = p.path("discountCent").asLong();
        check(subtotal-discount==p.path("amountCent").asLong() && discount>0);
        String source = p.path("source").asText();
        if ("FLASH".equals(b.kind)) {
            check("DIRECT".equals(source) && b.sku.equals(p.path("skuId").asText()) && p.path("quantity").asInt()==1
                    && subtotal-discount==b.sale);
        } else {
            check(Set.of("DIRECT","CART").contains(source) && subtotal>=b.threshold && discount==b.reduction);
        }
    }
}
