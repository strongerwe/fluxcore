package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.order.Checkout.*;
import io.fluxcore.reliable.SaleEvents;
import io.fluxcore.security.OrderRoute;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import static io.fluxcore.reliable.SaleEvents.one;
import static io.fluxcore.security.OrderRoute.*;

/**
 * 在订单锁内裁决售后资格、审核、退回与发件。
 *
 * <p>类型：class；源文件：AfterSales.java</p>
 * <p>创建时间：2026-12-30 14:44:27</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Service
@Profile("order-local & payment-local & fulfillment-local & after-sales-local")
class AfterSales {
    static final Set<String> STATES = Set.of("ALL","PENDING_REVIEW","REJECTED","WITHDRAWN","WAIT_RETURN",
            "WAIT_INSPECTION","REFUNDING","RESTOCKING","COMPLETED","REVIEW");
    JdbcTemplate database() { return db; }
    SaleEvents transport() { return events; }
    private final JdbcTemplate db;
    private final SaleEvents events;
    private final Checkout auth;
    private final FulfillmentMapper mapper;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final ObjectMapper json;

    AfterSales(JdbcTemplate db, Checkout auth, FulfillmentMapper mapper, TransactionTemplate tx, Environment env, ObjectMapper json) {
        this.db=db;
        this.auth=auth;
        this.mapper=mapper;
        this.tx=tx;
        this.json=json;
        events=new SaleEvents(db,json);
        enabled=env.getProperty("fluxcore.after-sales.accept-new",Boolean.class,false);
        if (mapper.saleSchema()!=1) {
            throw new IllegalStateException("缺少 Order V6");
        }
    }

    record User(Actor actor,boolean buyer,boolean review,boolean inspect) {
        String domain() { return buyer ? "MALL" : "ADMIN"; }
        Long owner() { return buyer ? actor.id() : null; }
        void require(String action) {
            if ((action.equals("SALE_REVIEW") && !review) || (action.equals("SALE_INSPECT") && !inspect)) {
                throw new Failure(403,"FORBIDDEN");
            }
        }
    }

    private User verify(Actor actor,OrderRoute route) {
        if (route.mall()) {
            auth.verifyActor(actor,true);
            return new User(actor,true,false,false);
        }
        var me=auth.get(actor,18082,"admin/me");
        var perms=me.path("permissions").valueStream().map(JsonNode::asText).toList();
        if (!Long.toString(actor.id()).equals(me.path("id").asText()) || !perms.contains("after-sales:read")) {
            throw new Failure(403,"FORBIDDEN");
        }
        boolean admin="ADMIN".equals(me.path("role").asText());
        var user=new User(actor,false,admin && perms.contains("after-sales:review"),admin && perms.contains("after-sales:inspect"));
        user.require(route.name());
        return user;
    }

    static void check(boolean condition) {
        if (!condition) {
            throw new Failure(400,"INVALID_ARGUMENT");
        }
    }

    static Map<String,Object> found(List<Map<String,Object>> rows) {
        if (rows.isEmpty()) {
            throw new Failure(404,"NOT_FOUND");
        }
        return rows.getFirst();
    }

    record Order(long id,String no,long customer,String payment,long amount,String reason,Instant deadline,String tracking,String current) {
        String type() { return deadline==null ? "REFUND_ONLY" : "RETURN_REFUND"; }
    }

    private Order order(String no,Long owner,boolean lock) {
        var rows=db.query("""
                SELECT t.id,t.customer_id,t.payment_no,t.amount_cent,f.tracking_no,a.case_no,
                  TIMESTAMPADD(HOUR,168,f.received_at) deadline,
                  CASE WHEN t.promotion IS NOT NULL OR t.benefit_state!='NONE' THEN 'UNSUPPORTED_PROMOTION'
                   WHEN t.status!='PAID' OR t.payment_state!='SUCCEEDED' OR t.stock_state!='CONFIRMED'
                     OR t.stock_review OR t.benefit_review THEN 'UNSETTLED'
                   WHEN t.payment_no IS NULL THEN 'UNSETTLED'
                   WHEN t.amount_cent<=0 THEN 'ZERO_AMOUNT'
                   WHEN f.shipped_at IS NOT NULL AND f.received_at IS NULL THEN 'IN_TRANSIT'
                   WHEN a.id IS NOT NULL THEN IF(a.refund_at IS NULL,'ACTIVE_CASE','REFUNDED')
                   WHEN f.received_at>UTC_TIMESTAMP(6) THEN 'UNSETTLED'
                   WHEN UTC_TIMESTAMP(6)>=TIMESTAMPADD(HOUR,168,f.received_at) THEN 'EXPIRED' END reason
                FROM trade_order t LEFT JOIN order_fulfillment f ON f.order_id=t.id
                LEFT JOIN after_sale a ON a.guard_order_id=t.id
                WHERE t.order_no=? AND (? IS NULL OR t.customer_id=?)
                """+(lock?" FOR UPDATE":""),(rs,k)->new Order(rs.getLong(1),no,rs.getLong(2),rs.getString(3),
                rs.getLong(4),rs.getString("reason"),rs.getTimestamp("deadline")==null ? null : rs.getTimestamp("deadline").toInstant(),
                rs.getString(5),rs.getString(6)),no,owner,owner);
        if (rows.isEmpty()) {
            throw new Failure(404,"NOT_FOUND");
        }
        return rows.getFirst();
    }

    private static void utc(Map<String,Object> row) {
        row.replaceAll((name,value)->value instanceof java.time.LocalDateTime local
                ? local.toInstant(java.time.ZoneOffset.UTC) : value);
    }

    private static final String SUMMARY = """
            SELECT case_no caseNo,order_no orderNo,type,state,amount_cent amountCent,created_at createdAt,updated_at updatedAt
            FROM after_sale
            """;

    private Object page(User u,Map<String,String> params,String no) {
        String state=params.getOrDefault("state","ALL"), sale=params.get("caseNo");
        check(STATES.contains(state) && (no==null || no.matches("FC[A-F0-9]{32}"))
                && (sale==null || no==null && sale.matches("AS[A-F0-9]{32}")));
        String filter=u.domain()+u.actor.id()+":"+state+":"+no+":"+sale;
        String mark=HexFormat.of().formatHex(SaleEvents.hash(json.valueToTree(filter)),0,12);
        long before=Long.MAX_VALUE;
        String cursor=params.get("cursor");
        if (cursor!=null) {
            check(cursor.matches(mark+"_[1-9][0-9]{0,17}"));
            before=Long.parseLong(cursor.substring(mark.length()+1));
        }
        var rows=db.queryForList(SUMMARY.replace("SELECT case_no","SELECT id,case_no")+"""
                WHERE id<? AND (? IS NULL OR customer_id=?) AND (?='ALL' OR state=?)
                AND (? IS NULL OR order_no=?) AND (? IS NULL OR case_no=?) ORDER BY id DESC LIMIT 21
                """,before,u.owner(),u.owner(),state,state,no,no,sale,sale);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("nextCursor",rows.size()>20 ? mark+"_"+rows.get(19).get("id") : null);
        var items=rows.subList(0,Math.min(rows.size(),20));
        items.forEach(row->{
            row.remove("id");
            utc(row);
        });
        out.put("items",items);
        return out;
    }

    private Map<String,Object> receipt(User u,String key) {
        var rows=db.queryForList("""
                SELECT a.case_no caseNo,h.action,h.created_at acceptedAt,h.digest FROM after_sale_action h
                JOIN after_sale a ON a.id=h.case_id WHERE h.domain=? AND h.actor_id=? AND h.request_id=?
                """,u.domain(),u.actor.id(),key);
        if (rows.isEmpty()) {
            return null;
        }
        var row=rows.getFirst();
        u.require(row.get("action").toString());
        return row;
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Object read(Actor actor,OrderRoute route,String ref,String last,Map<String,String> params) {
        var u=verify(actor,route);
        if (route==SALE_LIST) {
            return page(u,params,params.get("orderNo"));
        }
        if (route==SALE_APPLY) {
            var t=order(ref,u.owner(),false);
            String reason=enabled ? t.reason : "DISABLED";
            Map<String,Object> data=new LinkedHashMap<>();
            data.put("reasonCode",reason);
            data.put("eligible",reason==null);
            data.put("type",reason==null?t.type():null);
            data.put("amountCent",t.amount);
            data.put("deadlineAt",t.deadline);
            data.put("currentCaseNo",t.current);
            data.put("history",page(u,params,ref));
            return data;
        }
        if (route==SALE_ADMIN_REQUEST || route==SALE_MALL_REQUEST) {
            var row=receipt(u,last);
            if (row==null) {
                throw new Failure(404,"NOT_FOUND");
            }
            row.remove("digest");
            utc(row);
            return row;
        }
        return detail(u,ref);
    }

    private Map<String,Object> detail(User u,String sale) {
        var row=found(db.queryForList(SUMMARY.replace("SELECT case_no",
                "SELECT id,order_id,version,reason,currency,review_stage reviewStage,refund_at refundAt,restocked_at restockedAt,case_no")
                +" WHERE case_no=? AND (? IS NULL OR customer_id=?)",sale,u.owner(),u.owner()));
        Object id=row.remove("id");
        row.put("lines",mapper.lines((Long)row.remove("order_id")));
        String state=row.get("state").toString();
        List<String> actions=new ArrayList<>();
        if (state.equals("PENDING_REVIEW")) {
            if (u.buyer) {
                actions.add("withdraw");
            } else if (u.review) {
                actions.add("review");
            }
        } else if (state.equals("WAIT_RETURN") && u.buyer) {
            actions.add("return-shipment");
        } else if (state.equals("WAIT_INSPECTION") && u.inspect) {
            actions.add("inspection");
        }
        row.put("allowedActions",actions);
        var shipments=db.queryForList("SELECT carrier,tracking_no trackingNo,sent_at sentAt FROM after_sale_return WHERE case_id=?",id);
        shipments.forEach(AfterSales::utc);
        row.put("returnShipment",shipments.isEmpty()?null:shipments.getFirst());
        if (!shipments.isEmpty() && !u.buyer && !(u.inspect && state.equals("WAIT_INSPECTION"))) {
            shipments.getFirst().compute("trackingNo",(k,v)->"***"+v.toString().substring(v.toString().length()-4));
        }
        if (u.buyer) {
            row.remove("reviewStage");
        }
        utc(row);
        var timeline=db.queryForList("SELECT action,after_state state,created_at `at`,reason_code reasonCode"
                +(u.buyer?"":",CONCAT(domain,'***',RIGHT(actor_id,1)) maskedOperator,trace_id traceId")
                +" FROM after_sale_action WHERE case_id=? ORDER BY id",id);
        timeline.forEach(AfterSales::utc);
        row.put("timeline",timeline);
        return row;
    }

    private static String text(JsonNode body,String name) {
        check(body.path(name).isTextual());
        return body.get(name).asText();
    }

    static Map<String,Object> normalize(OrderRoute route,JsonNode body) {
        check(body.isObject());
        Map<String,Object> values=new TreeMap<>();
        if (route==SALE_APPLY) {
            String reason=text(body,"reason");
            check(Set.of("CHANGED_MIND","WRONG_ITEM","OTHER").contains(reason));
            values.put("reason",reason);
        } else {
            var version=body.path("version");
            check(version.isIntegralNumber() && version.canConvertToLong() && version.asLong()>=0);
            values.put("version",version.asLong());
            if (route==SALE_RETURN) {
                var parcel=new FulfillmentService.Parcel(text(body,"carrier"),text(body,"trackingNo"));
                values.put("carrier",parcel.carrier());
                values.put("trackingNo",parcel.trackingNo());
            } else if (route==SALE_REVIEW || route==SALE_INSPECT) {
                boolean review=route==SALE_REVIEW;
                String decision=text(body,"decision");
                values.put("decision",decision);
                if (!decision.equals(review?"APPROVE":"ACCEPT")) {
                    check(decision.equals(review?"REJECT":"EXCEPTION"));
                    String reason=text(body,"reasonCode");
                    check((review?Set.of("INELIGIBLE","EVIDENCE_MISMATCH"):Set.of("DAMAGED","INCOMPLETE","WRONG_ITEM")).contains(reason));
                    values.put("reasonCode",reason);
                }
            } else {
                check(route==SALE_WITHDRAW);
            }
        }
        check(body.size()==values.size());
        return values;
    }

    private FulfillmentService.Result replay(User u,Map<String,Object> row,byte[] digest) {
        if (!Arrays.equals((byte[])row.get("digest"),digest)) {
            throw new Failure(409,"KEY_CONFLICT");
        }
        return new FulfillmentService.Result(200,detail(u,row.get("caseNo").toString()));
    }

    FulfillmentService.Result write(Actor actor,OrderRoute route,String ref,String key,JsonNode body) {
        var user=verify(actor,route);
        var values=normalize(route,body);
        byte[] digest=SaleEvents.hash(json.valueToTree(List.of(route.name(),ref,values)));
        String no=route==SALE_APPLY ? ref : found(db.queryForList(
                "SELECT order_no FROM after_sale WHERE case_no=? AND (? IS NULL OR customer_id=?)",
                ref,user.owner(),user.owner())).get("order_no").toString();
        try {
            return tx.execute(status->{
                if (mapper.lockOrder(no,user.owner())==null) {
                    throw new Failure(404,"NOT_FOUND");
                }
                var u=verify(actor,route);
                var prior=receipt(u,key);
                if (prior!=null) {
                    return replay(u,prior,digest);
                }
                var t=order(no,u.owner(),true);
                return change(u,t,route,ref,key,digest,values);
            });
        } catch (DuplicateKeyException collision) {
            var u=verify(actor,route);
            var prior=receipt(u,key);
            if (prior!=null) {
                return replay(u,prior,digest);
            }
            throw new Failure(409,route==SALE_RETURN?"TRACKING_CONFLICT":"STATE_CONFLICT");
        }
    }

    private FulfillmentService.Result change(User u,Order t,OrderRoute route,String sale,String key,
                                              byte[] digest,Map<String,Object> input) {
        String before=null;
        String next="PENDING_REVIEW";
        String trace=u.actor.trace();
        if (route==SALE_APPLY) {
            if (!enabled || t.reason!=null) {
                throw new Failure(409,"STATE_CONFLICT");
            }
            sale="AS"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
            one(db.update("""
                    INSERT INTO after_sale(case_no,order_id,order_no,payment_no,customer_id,amount_cent,currency,
                      type,state,reason,deadline_at,created_at,updated_at)
                    VALUES(?,?,?,?,?,?,'CNY',?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    """,sale,t.id,t.no,t.payment,t.customer,t.amount,t.type(),next,input.get("reason"),
                    t.deadline==null?null:Timestamp.from(t.deadline)));
        } else {
            var row=found(db.queryForList("SELECT * FROM after_sale WHERE case_no=? FOR UPDATE",sale));
            long version=(long)input.get("version");
            if (!Objects.equals(row.get("version"),version)) {
                throw new Failure(409,"VERSION_CONFLICT");
            }
            before=row.get("state").toString();
            String expected=switch (route) {
                case SALE_RETURN -> "WAIT_RETURN";
                case SALE_INSPECT -> "WAIT_INSPECTION";
                default -> "PENDING_REVIEW";
            };
            if (!expected.equals(before) || !sale.equals(t.current) || !"ACTIVE_CASE".equals(t.reason)
                    || !t.type().equals(row.get("type")) || !Objects.equals(t.payment,row.get("payment_no"))
                    || !Objects.equals(t.amount,row.get("amount_cent"))) {
                throw new Failure(409,"STATE_CONFLICT");
            }
            next=switch (route) {
                case SALE_WITHDRAW -> "WITHDRAWN";
                case SALE_REVIEW -> "REJECT".equals(input.get("decision"))?"REJECTED":
                        t.deadline==null?"REFUNDING":"WAIT_RETURN";
                case SALE_INSPECT -> "ACCEPT".equals(input.get("decision"))?"REFUNDING":"REVIEW";
                case SALE_RETURN -> {
                    if (Objects.equals(t.tracking,input.get("trackingNo"))) {
                        throw new Failure(409,"TRACKING_CONFLICT");
                    }
                    one(db.update("INSERT INTO after_sale_return VALUES(?,?,?,UTC_TIMESTAMP(6))",
                            row.get("id"),input.get("carrier"),input.get("trackingNo")));
                    yield "WAIT_INSPECTION";
                }
                default -> throw new Failure(400,"INVALID_ARGUMENT");
            };
            one(db.update("""
                    UPDATE after_sale SET state=?,version=version+1,review_stage=?,updated_at=UTC_TIMESTAMP(6)
                    WHERE id=? AND state=? AND version=?
                    """,next,next.equals("REVIEW")?"INSPECTION":null,row.get("id"),before,version));
            if (next.equals("REFUNDING")) {
                events.send("RefundPayment",sale,version+1,null,trace,Map.of("orderNo",t.no,
                        "paymentNo",t.payment,"amountCent",t.amount,"currency","CNY"));
            }
        }
        audit(sale,u.actor.id(),u.domain(),key,route.name(),before,next,(String)input.get("reasonCode"),digest,trace);
        return new FulfillmentService.Result(route==SALE_APPLY?201:next.equals("REFUNDING")?202:200,detail(u,sale));
    }

    void audit(String sale,long actor,String domain,String key,String action,String before,String next,
               String reason,byte[] digest,String trace) {
        one(db.update("""
                INSERT INTO after_sale_action(case_id,actor_id,domain,request_id,action,before_state,after_state,
                  reason_code,digest,trace_id,created_at)
                SELECT id,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6) FROM after_sale WHERE case_no=?
                """,actor,domain,key,action,before,next,reason,digest,trace,sale));
    }
}
