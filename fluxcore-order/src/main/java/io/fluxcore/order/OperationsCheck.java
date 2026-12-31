package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.reliable.SaleEvidence;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 并行读取支付与库存证据，逐段核对售后事件与账务。
 *
 * <p>类型：class；源文件：OperationsCheck.java</p>
 * <p>创建时间：2026-12-31 22:14:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-31
 */
@Service
@Profile("after-sales-ops-local & after-sales-local & fulfillment-local & payment-local & order-local")
class OperationsCheck implements AutoCloseable {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final String paymentKey, inventoryKey;
    private final HttpClient client;
    private static final String SQL = """
            SELECT id,case_no caseNo,order_no orderNo,payment_no paymentNo,state,amount_cent amountCent,
            CAST(version AS CHAR) version,currency,refund_at refundAt,restocked_at restockedAt
            FROM after_sale WHERE case_no=?
            """;

    OperationsCheck(JdbcTemplate db,ObjectMapper json,Environment env) {
        this.db = db;
        this.json = json;
        paymentKey = SaleEvidence.key(env.getProperty("fluxcore.after-sales.ops.payment-key"));
        inventoryKey = SaleEvidence.key(env.getProperty("fluxcore.after-sales.ops.inventory-key"));
        if (paymentKey.equals(inventoryKey)) {
            throw new IllegalStateException("Separate evidence credentials required");
        }
        client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofMillis(500)).build();
    }

    @Override
    public void close() {
        client.close();
    }

    private CompletableFuture<JsonNode> request(Map<String,Object> row,boolean payment) {
        String source = payment ? "payment" : "inventory";
        String path = "/internal/after-sales/"+row.get("caseNo")+"/evidence";
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+(payment ? 18086 : 18084)+path))
                .header("Authorization","Bearer "+(payment ? paymentKey : inventoryKey))
                .header("X-Order-No",row.get("orderNo").toString()).timeout(Duration.ofMillis(500));
        if (payment) {
            req.header("X-Payment-No",row.get("paymentNo").toString());
        }
        var pending = client.sendAsync(req.GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        return pending.thenApply(response -> {
            try {
                if (response.statusCode()==200 && response.body().length<=65536) {
                    var data = json.readTree(response.body());
                    if (data!=null && source.equals(data.path("source").asText())
                            && row.get("orderNo").equals(data.path("orderNo").asText())
                            && row.get("caseNo").equals(data.path("caseNo").asText())
                            && data.path("sent").isArray() && data.path("received").isArray()
                            && (payment || data.path("confirmed").isArray() && data.path("restocked").isArray())
                            && (data.path("ledger").isEmpty() ? "ABSENT" : "PRESENT").equals(data.path("status").asText())
                            && data.path("original").isArray() && data.path("ledger").isArray()) {
                        validate(data,payment);
                        return data;
                    }
                }
                throw new IllegalStateException("Invalid evidence");
            } catch (java.io.IOException ex) {
                throw new CompletionException(ex);
            }
        }).orTimeout(500,TimeUnit.MILLISECONDS).exceptionally(error -> {
            pending.cancel(true);
            org.slf4j.LoggerFactory.getLogger(OperationsCheck.class).warn("Evidence unavailable source={} type={}",
                    source,error.getClass().getSimpleName());
            return json.getNodeFactory().missingNode();
        });
    }

    static void validate(JsonNode data,boolean payment) {
        Instant.parse(data.path("checkedAt").asText());
        for (var original : data.path("original")) {
            if (payment ? !original.path("amountCent").isIntegralNumber() || !original.hasNonNull("state")
                    || !original.hasNonNull("paymentNo") || !original.hasNonNull("currency")
                    : !original.hasNonNull("skuId") || !original.path("quantity").isIntegralNumber()) {
                throw new IllegalArgumentException("Incomplete original");
            }
        }
        for (String field : List.of("sent","received")) {
            for (var event : data.path(field)) {
                if (!event.path("digest").asText().matches("[0-9A-F]{64}")
                        || !event.hasNonNull("conflict") || event.path("status").asText().isBlank()
                        || event.path("eventType").asText().isBlank()
                        || event.path("eventId").asText().isBlank() || event.path("commandId").asText().isBlank()) {
                    throw new IllegalArgumentException("Incomplete event");
                }
            }
        }
        for (var item : data.path("ledger")) {
            if (!item.hasNonNull("commandId") || !item.hasNonNull("caseNo") || !item.hasNonNull("orderNo")
                    || !item.hasNonNull("refundNo") || (payment && (!item.hasNonNull("paymentNo")
                    || !item.hasNonNull("currency") || !item.path("amountCent").isIntegralNumber()))) {
                throw new IllegalArgumentException("Incomplete ledger");
            }
        }
    }

    Map<String,Object> inspect(String sale) {
        var rows = db.queryForList(SQL,sale);
        if (rows.isEmpty()) {
            throw new Checkout.Failure(404,"NOT_FOUND");
        }
        var row = rows.getFirst();
        var local = SaleEvidence.messages(db,sale);
        long start = System.nanoTime();
        var pay = request(row,true);
        var stock = request(row,false);
        var lines = db.queryForList("""
                SELECT CAST(l.sku_id AS CHAR) skuId,l.quantity FROM order_line l JOIN after_sale a ON l.order_id=a.order_id
                WHERE a.case_no=? ORDER BY l.sku_id
                """,sale);
        var p = pay.join();
        var i = stock.join();
        var facts = reconcile(json.valueToTree(row),json.valueToTree(local),p,i,json.valueToTree(lines));
        if (System.nanoTime()-start>TimeUnit.MILLISECONDS.toNanos(800)) {
            facts.put("conclusion","UNKNOWN");
        }
        var fresh = SaleEvidence.messages(db,sale);
        if (!row.equals(db.queryForMap(SQL,sale)) || !local.get("sent").equals(fresh.get("sent"))
                || !local.get("received").equals(fresh.get("received"))) {
            facts.put("conclusion","STALE");
        }
        for (String key : List.of("caseNo","orderNo","state","amountCent","version","currency")) {
            facts.put(key,row.get(key));
        }
        facts.put("checkedAt",Instant.now().toString());
        facts.put("decision",Map.of("allowed",false,"blockCode","DLQ_UNKNOWN"));
        return facts;
    }

    static Map<String,Object> reconcile(JsonNode row,JsonNode local,JsonNode pay,JsonNode stock,JsonNode lines) {
        var result = new LinkedHashMap<String,Object>();
        var steps = new ArrayList<Map<String,Object>>();
        boolean unknown = pay.isMissingNode() || stock.isMissingNode();
        String state = row.path("state").asText();
        boolean inactive = Set.of("WITHDRAWN","REJECTED","PENDING_REVIEW","WAIT_RETURN","WAIT_INSPECTION").contains(state);
        boolean conflict = state.equals("REVIEW") || (state.equals("RESTOCKING") && !row.hasNonNull("refundAt"));
        boolean complete = row.path("state").asText().equals("COMPLETED")
                && row.hasNonNull("refundAt") && row.hasNonNull("restockedAt");
        String[] types = {"RefundPayment","PaymentRefunded","RestockOrder","OrderRestocked"};
        String refund = pay.at("/ledger/0/refundNo").asText();
        String command = "";
        for (int k=0;k<4;k++) {
            boolean payment = k<2, outbound = k%2==0;
            var remote = payment ? pay : stock;
            var sender = outbound ? local : remote;
            var receiver = outbound ? remote : local;
            String type = types[k];
            String failed = payment ? "RefundConflict" : "RestockConflict";
            var sent = sender.path("sent").valueStream().filter(e -> type.equals(e.path("eventType").asText())
                    || (!outbound && failed.equals(e.path("eventType").asText()))).toList();
            var event = sent.isEmpty() ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : sent.getFirst();
            String id = event.path("eventId").asText();
            if (outbound) {
                command = id;
            }
            var inbox = receiver.path("received").valueStream().filter(e -> type.equals(e.path("eventType").asText())
                    || (!outbound && failed.equals(e.path("eventType").asText()))).toList();
            boolean consumed = !id.isEmpty() && inbox.size()==1 && "DONE".equals(inbox.getFirst().path("status").asText());
            boolean mismatch = sent.size()>1 || inbox.size()>1 || event.path("conflict").asInt()!=0
                    || (!sent.isEmpty() && (!type.equals(event.path("eventType").asText())
                    || !command.equals(event.path("commandId").asText()) || id.isBlank()));
            for (var received : inbox) {
                mismatch |= !type.equals(received.path("eventType").asText()) || received.path("conflict").asInt()!=0 || (!sender.isMissingNode()
                        && (!id.equals(received.path("eventId").asText()) || !command.equals(received.path("commandId").asText())
                        || !event.path("digest").isTextual() || !event.path("digest").equals(received.path("digest"))));
            }
            boolean future = inactive || (!payment && state.equals("REFUNDING"));
            String ledger = remote.isMissingNode() || (!payment && pay.isMissingNode()) ? "UNKNOWN"
                    : inactive ? "NOT_STARTED" : ledger(row,remote,lines,payment,command,refund);
            if (future && (!sent.isEmpty() || !inbox.isEmpty() || remote.path("ledger").valueStream()
                    .anyMatch(item -> row.path("caseNo").equals(item.path("caseNo"))))) {
                mismatch = true;
            }
            if (!outbound && ledger.equals("MATCH")) {
                ledger = row.hasNonNull(payment ? "refundAt" : "restockedAt") ? "MATCH" : "ABSENT";
            }
            if (future && ledger.equals("ABSENT")) {
                ledger = "NOT_STARTED";
            }
            conflict |= mismatch || ledger.equals("CONFLICT");
            complete &= consumed && ledger.equals("MATCH") && "SENT".equals(event.path("status").asText());
            var step = new LinkedHashMap<String,Object>();
            step.put("type",type);
            step.put("source",outbound ? "order" : payment ? "payment" : "inventory");
            step.put("checkedAt",sender.path("checkedAt").asText(""));
            step.put("eventId",id);
            step.put("commandId",command);
            step.put("status",event.path("status").asText(sender.isMissingNode() ? "UNKNOWN" : future ? "NOT_STARTED" : "ABSENT"));
            step.put("attempts",event.path("attempts").asInt());
            step.put("errorCode",event.path("errorCode").asText(""));
            step.put("consumption",receiver.isMissingNode() ? "UNKNOWN" : mismatch ? "CONFLICT" : consumed ? "DONE" : "ABSENT");
            step.put("deadLetter","UNKNOWN");
            step.put("ledger",ledger);
            steps.add(step);
        }
        if (!unknown && "COMPLETED".equals(state) && !complete) {
            conflict = true;
        }
        result.put("steps",steps);
        result.put("conclusion",conflict ? "CONFLICT" : unknown ? "UNKNOWN" : complete ? "CONSISTENT" : "PROCESSING");
        return result;
    }

    private static boolean sameLines(JsonNode lines,JsonNode other) {
        if (!other.isArray() || lines.size()!=other.size()) {
            return false;
        }
        for (int i=0;i<lines.size();i++) {
            if (!lines.get(i).path("skuId").equals(other.get(i).path("skuId"))
                    || !other.get(i).path("quantity").isIntegralNumber()
                    || lines.get(i).path("quantity").asLong()!=other.get(i).path("quantity").asLong()) {
                return false;
            }
        }
        return true;
    }

    private static String ledger(JsonNode row,JsonNode remote,JsonNode lines,boolean payment,String command,String refund) {
        var original = remote.path("original");
        if (payment ? original.size()!=1 || original.get(0).path("amountCent").asLong()!=row.path("amountCent").asLong()
                || !"SUCCEEDED".equals(original.get(0).path("state").asText())
                || !row.path("paymentNo").equals(original.get(0).path("paymentNo"))
                || !"CNY".equals(original.get(0).path("currency").asText())
                : lines.isEmpty() || !sameLines(lines,original) || !sameLines(lines,remote.path("confirmed"))) {
            return "CONFLICT";
        }
        var records = remote.path("ledger");
        if (records.isEmpty()) {
            return !payment && !remote.path("restocked").isEmpty() ? "CONFLICT" : "ABSENT";
        }
        var item = records.get(0);
        if (records.size()!=1 || !row.path("caseNo").equals(item.path("caseNo"))
                || !row.path("orderNo").equals(item.path("orderNo")) || !command.equals(item.path("commandId").asText())
                || refund.isBlank() || !refund.equals(item.path("refundNo").asText())) {
            return "CONFLICT";
        }
        boolean valid = payment ? row.path("paymentNo").equals(item.path("paymentNo"))
                && row.path("amountCent").asLong()==item.path("amountCent").asLong()
                && "CNY".equals(item.path("currency").asText()) : sameLines(lines,remote.path("restocked"));
        return valid ? "MATCH" : "CONFLICT";
    }
}
