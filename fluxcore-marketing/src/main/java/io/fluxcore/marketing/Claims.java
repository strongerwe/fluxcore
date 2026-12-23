package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.common.EventEnvelope;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.reliable.MessageConflict;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static io.fluxcore.marketing.Campaigns.*;

/**
 * 持久受理领取并按原始发放事件生成唯一权益。
 *
 * <p>类型：class；源文件：Claims.java</p>
 * <p>创建时间：2026-12-21 12:02:50</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@Service
@Profile("marketing-local")
class Claims {
    private final Campaigns c;
    private final MarketingQueries queries;
    private final ClaimGate gate;
    private final ObjectMapper json;

    Claims(Campaigns c, MarketingQueries queries, ClaimGate gate, ObjectMapper json) {
        this.c = c;
        this.queries = queries;
        this.gate = gate;
        this.json = json;
    }

    Result submit(long owner,String key,String ip,String trace) {
        return submitAsync(owner,key,ip,trace,null).join();
    }

    CompletableFuture<Result> submitAsync(long owner,String key,String ip,String trace,
                                          FlashReview review) {
        long start = System.nanoTime();
        var old = queries.claim(owner,key);
        if (old != null) {
            return CompletableFuture.completedFuture(new Result(200,old));
        }
        var w = gate.window(key,false);
        String token = uuid();
        long admitted = gate.take(w,owner,ip,token);
        if (review != null && admitted == 0 && "FLASH".equals(w.kind())) {
            return review.register(w,owner,start);
        }
        if (admitted != 1) {
            old = queries.claim(owner,key);
            if (old != null) {
                return CompletableFuture.completedFuture(new Result(200,old));
            }
            if (admitted == 0 && gate.window(key,false).left() == 0) {
                throw new Problem(409,"SOLD_OUT");
            }
            throw new Problem(503,admitted == -2 ? "MARKETING_UNAVAILABLE" : "CLAIM_UNKNOWN");
        }
        try {
            var result = c.tx.execute(tx -> {
                var locked = gate.window(key,true);
                var existing = queries.claim(owner,key);
                if (existing != null) {
                    return new Result(200,existing);
                }
                locked.live();
                if (locked.epoch() != w.epoch()) {
                    throw new Problem(503,"MARKETING_UNAVAILABLE");
                }
                if (locked.left() == 0) {
                    throw new Problem(409,"SOLD_OUT");
                }
                if (c.db.update("""
                    UPDATE campaign SET queued=queued+1 WHERE id=? AND epoch=? AND stage='PUBLISHED'
                    AND gate='READY' AND start_at<=UTC_TIMESTAMP(6) AND end_at>UTC_TIMESTAMP(6) AND queued+issued<quota
                    """,key,w.epoch()) != 1) {
                    throw new Problem(409,"ENDED");
                }
                var claim = uuid();
                c.db.update("""
                    INSERT INTO claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
                    VALUES(?,?,?,'QUEUED',?,?,?,UTC_TIMESTAMP(6))
                    """,claim,key,owner,token,w.epoch(),trace);
                var event = new EventEnvelope<>(uuid(),"GrantBenefit",claim,1,locked.now(),trace,1,
                        Map.of("claimId",claim,"campaignId",key,"customerId",Long.toString(owner)));
                outbox(event);
                return new Result(202,queries.claim(owner,key));
            });
            gate.finish(w,owner,token,result.status() == 200);
            return CompletableFuture.completedFuture(result);
        } catch (Problem e) {
            gate.finish(w,owner,token,true);
            throw e;
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("领取待查 trace={} cause={}",trace,e.getClass().getSimpleName());
            throw new Problem(503,"CLAIM_UNKNOWN");
        }
    }

    void outbox(EventEnvelope<?> event) {
        c.db.update("""
            INSERT INTO marketing_outbox(event_id,aggregate_id,event_type,envelope,due_at,created_at)
            VALUES(?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
            """,event.eventId(),event.aggregateId(),event.eventType(),json.valueToTree(event).toString());
    }

    void grant(JsonNode event) {
        String claim = event.path("aggregateId").asText(), eid = event.path("eventId").asText();
        var p = event.path("payload");
        String key = p.path("campaignId").asText(), owner = p.path("customerId").asText();
        var body = event.toString();
        c.tx.executeWithoutResult(tx -> {
            Integer exact = c.db.queryForObject("""
                SELECT COUNT(*) FROM marketing_outbox WHERE event_id=? AND aggregate_id=?
                AND event_type='GrantBenefit' AND envelope=CAST(? AS JSON)
                """,Integer.class,eid,claim,body);
            if (exact != 1) {
                MessageConflict.record(c.db,body,eid,"",event.path("traceId").asText(),"GRANT_MISMATCH");
                return;
            }
            var window = gate.window(key,true);
            var state = one(c.db.queryForList("SELECT state FROM claim WHERE id=? AND customer_id=? AND campaign_id=? FOR UPDATE",
                    String.class,claim,owner,key));
            if (!state.equals("QUEUED")) {
                return;
            }
            c.db.update("""
                INSERT INTO marketing_inbox(event_id,aggregate_id,event_type,command_id,digest,envelope,received_at)
                VALUES(?,?,'GrantBenefit',?,SHA2(?,256),?,UTC_TIMESTAMP(6))
                """,eid,claim,eid,body,body);
            var time = utc(window.now());
            int granted = c.db.update("""
                INSERT INTO benefit(id,claim_id,customer_id,campaign_id,rule_version,kind,issued_at,expires_at,state)
                SELECT ?,?,?,id,rule_version,kind,?,IF(kind='FLASH',TIMESTAMPADD(MINUTE,5,?),use_until),'AVAILABLE'
                FROM campaign WHERE id=? AND (kind='FLASH' OR use_until>?)
                """,uuid(),claim,owner,time,time,key,time);
            if (c.db.update("UPDATE campaign SET queued=queued-1,issued=issued+? WHERE id=? AND queued>0",granted,key) != 1
                    || c.db.update("UPDATE claim SET state=?,reason=?,finished_at=? WHERE id=? AND state='QUEUED'",
                    granted == 1 ? "GRANTED" : "FAILED",granted == 1 ? null : "COUPON_EXPIRED",time,claim) != 1) {
                throw new IllegalStateException("领取计数不一致");
            }
        });
    }
}
