package io.fluxcore.marketing;

import com.fasterxml.jackson.databind.JsonNode;
import io.fluxcore.mall.PrivateEndpoint.Problem;
import io.fluxcore.marketing.GrantAuditMapper.Evidence;
import io.fluxcore.marketing.GrantAuditMapper.Key;
import io.fluxcore.marketing.Campaigns.Result;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import static io.fluxcore.marketing.Campaigns.require;

/**
 * 按营销发件证据控制单次人工恢复并原子记录处置结果。
 *
 * <p>类型：class；源文件：GrantMessages.java</p>
 * <p>创建时间：2026-12-28 11:51:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-28
 */
@Component
@Profile("marketing-local")
class GrantMessages {
    private final GrantAuditMapper events;
    private final GrantDecisionMapper decisions;
    private final Environment env;
    private final TransactionTemplate tx;

    GrantMessages(GrantAuditMapper events, GrantDecisionMapper decisions, Environment env,
                  PlatformTransactionManager manager) {
        this.events = events;
        this.decisions = decisions;
        this.env = env;
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tx.setTimeout(5);
    }

    private boolean enabled() {
        return env.getProperty("fluxcore.marketing.messages.enabled", Boolean.class, false)
                && env.getProperty("fluxcore.marketing.messages.requeue", Boolean.class, false)
                && env.getProperty("fluxcore.marketing.writes", Boolean.class, true);
    }

    private static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static String safeError(String code) {
        if (code == null) {
            return null;
        }
        return Set.of("LEASE_EXHAUSTED", "FLUSH_DISK_TIMEOUT", "FLUSH_SLAVE_TIMEOUT", "SLAVE_NOT_AVAILABLE",
                "MQBrokerException", "MQClientException", "RemotingTimeoutException", "InterruptedException")
                .contains(code) ? code : "DELIVERY_ERROR";
    }

    private static Map<String,Object> summary(Evidence row) {
        var data = new LinkedHashMap<String,Object>();
        data.put("eventId",row.eventId());
        data.put("claimId",row.claimId());
        data.put("campaignId",row.campaignId());
        data.put("status",row.status());
        data.put("attempts",row.attempts());
        data.put("dueAt",utc(row.dueAt()));
        data.put("lastErrorCode",safeError(row.lastError()));
        data.put("outcome",row.outcome());
        data.put("acceptedAt",utc(row.acceptedAt()));
        return data;
    }

    Object list(Map<String,String[]> params) {
        for (var entry : params.entrySet()) {
            require(Set.of("cursor","status","limit").contains(entry.getKey()) && entry.getValue().length == 1);
        }
        String status = params.getOrDefault("status",new String[]{"DEAD"})[0];
        String size = params.getOrDefault("limit",new String[]{"20"})[0];
        require(Set.of("DEAD","SENT","PENDING").contains(status) && size.matches("[1-9][0-9]?"));
        int limit = Integer.parseInt(size);
        require(limit <= 50);
        Key before = null;
        if (params.containsKey("cursor")) {
            var parts = params.get("cursor")[0].split("~",-1);
            require(parts.length == 3 && status.equals(parts[0]) && parts[1].length() <= 26 && uuid(parts[2]));
            try {
                before = new Key(LocalDateTime.parse(parts[1]),parts[2]);
            } catch (DateTimeException invalid) {
                throw new Problem(400,"INVALID_ARGUMENT");
            }
        }
        var rows = events.messages(status,before,limit+1);
        var page = new LinkedHashMap<String,Object>();
        page.put("items",rows.stream().limit(limit).map(GrantMessages::summary).toList());
        String next = null;
        if (rows.size() > limit) {
            var last = rows.get(limit-1);
            next = status+"~"+last.dueAt()+"~"+last.eventId();
        }
        page.put("nextCursor",next);
        return page;
    }

    private static boolean uuid(String id) {
        return id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    private static String blocked(Evidence row) {
        if (row.alreadyAccepted()) {
            return "ALREADY_ACCEPTED";
        }
        if (!"UNRESOLVED".equals(row.outcome())) {
            return row.outcome();
        }
        if (!"DEAD".equals(row.status()) || row.leased()) {
            return "NOT_EXHAUSTED";
        }
        if (!row.validCampaign() || !row.validVersion()) {
            return "INVALID_EVIDENCE";
        }
        if (row.acceptedAt() == null || row.acceptedAt().plusSeconds(120).isAfter(row.sampledAt())) {
            return "TOO_RECENT";
        }
        return null;
    }

    Object detail(String id) {
        return tx.execute(status -> {
            var row = load(id,false);
            var data = summary(row);
            String reason = enabled() ? blocked(row) : "REQUEUE_DISABLED";
            data.put("revision",row.revision());
            data.put("sampledAt",utc(row.sampledAt()));
            data.put("inboxPresent",row.inboxPresent());
            data.put("benefitPresent",row.benefitPresent());
            data.put("conflict","CONFLICT".equals(row.outcome()));
            data.put("eligible",reason == null);
            data.put("blockReason",reason);
            data.put("history", decisions.history(id).stream().map(d -> Map.of(
                    "operator","***"+Math.floorMod(d.staffId,100), "reasonCode",d.reasonCode,
                    "decision",d.decision, "blockReason",Objects.toString(d.blockReason,""),
                    "decidedAt",utc(d.decidedAt),"oldAttempts",d.oldAttempts)).toList());
            return data;
        });
    }

    private Evidence load(String id, boolean lock) {
        var row = events.detail(id,lock);
        if (row == null) {
            throw new Problem(404,"NOT_FOUND");
        }
        return row;
    }

    private static Object receiptData(GrantDecision d) {
        return Map.of("requestId",d.requestId,"eventId",d.eventId,"reasonCode",d.reasonCode,
                "decision",d.decision,"blockReason",Objects.toString(d.blockReason,""),
                "decidedAt",utc(d.decidedAt),"traceId",d.traceId);
    }

    Object receipt(long staff, String request) {
        var d = decisions.receipt(staff,request);
        if (d == null) {
            throw new Problem(404,"RECEIPT_NOT_FOUND");
        }
        return receiptData(d);
    }

    Result requeue(long staff, String event, JsonNode body, String trace, Runnable authorize) {
        String request = body.path("requestId").asText("");
        String reason = body.path("reasonCode").asText("");
        String revision = body.path("revision").asText("");
        require(body.size() == 3 && uuid(request) && body.path("revision").isTextual()
                && revision.matches("[a-f0-9]{64}") && Set.of("BROKER_RECOVERED","TRANSPORT_FIXED").contains(reason));
        var d = decisions.receipt(staff,request);
        if (d == null) {
            var hint = load(event,false);
            try {
                d = tx.execute(status -> decide(staff,request,hint,revision,reason,trace,authorize));
            } catch (DuplicateKeyException collision) {
                d = decisions.receipt(staff,request);
                if (d == null) {
                    throw new Problem(409,"ALREADY_ACCEPTED");
                }
            } catch (TransactionException unknown) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("grant decision unknown trace={}",trace);
                throw new Problem(503,"COMMIT_UNKNOWN");
            }
        }
        if (!event.equals(d.eventId) || !reason.equals(d.reasonCode) || !revision.equals(d.revision)) {
            throw new Problem(409,"KEY_REUSED");
        }
        if (!"ACCEPTED".equals(d.decision)) {
            throw new Problem(409,"ALREADY_ACCEPTED".equals(d.blockReason) ? d.blockReason : "STATE_CHANGED");
        }
        return new Result(202,receiptData(d));
    }

    private GrantDecision decide(long staff, String request, Evidence hint, String revision, String reason,
                                 String trace, Runnable authorize) {
        String id = hint.eventId();
        if (hint.campaignId() != null) {
            events.lockCampaign(hint.campaignId());
        }
        events.lockClaim(hint.claimId());
        events.lockEvent(id);
        Long conflict = events.lockConflicts(id);
        authorize.run();
        if (!enabled()) {
            throw new Problem(409,"REQUEUE_DISABLED");
        }
        // 先完成远程复核，再用数据库时间锁定并判断最新证据。
        var row = load(id,true);
        var previous = decisions.receipt(staff,request);
        if (previous != null) {
            return previous;
        }
        var d = new GrantDecision();
        d.staffId = staff;
        d.requestId = request;
        d.eventId = id;
        d.revision = revision;
        d.reasonCode = reason;
        d.traceId = trace;
        d.decidedAt = row.sampledAt();
        d.oldAttempts = row.attempts();
        d.oldStatus = row.status();
        d.oldError = safeError(row.lastError());
        d.blockReason = blocked(row);
        if (conflict != null || !Objects.equals(row.campaignId(),hint.campaignId())
                || !row.claimId().equals(hint.claimId())) {
            d.blockReason = "CONFLICT";
        } else if (d.blockReason == null && !revision.equals(row.revision())) {
            d.blockReason = "STATE_CHANGED";
        }
        d.decision = d.blockReason == null ? "ACCEPTED" : "REJECTED";
        if (d.blockReason == null && events.resume(id,row.attempts()) != 1) {
            throw new Problem(409,"STATE_CHANGED");
        }
        if (decisions.insert(d) != 1) {
            throw new Problem(503,"AUDIT_FAILED");
        }
        return d;
    }
}
