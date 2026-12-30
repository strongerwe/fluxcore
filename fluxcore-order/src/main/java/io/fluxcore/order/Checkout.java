package io.fluxcore.order;

import com.fasterxml.jackson.databind.*;
import io.fluxcore.security.AdminTokens;
import io.fluxcore.security.AdminTokens.Domain;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static io.fluxcore.security.AdminTokens.*;

/**
 * 使用当前主体读取权威地址、商品与库存提示，生成可复核的订单报价。
 *
 * <p>类型：class；源文件：Checkout.java</p>
 * <p>创建时间：2026-12-20 21:35:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@Component
@Profile("order-local")
class Checkout implements AutoCloseable {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Checkout.class);

    static <T> T timed(String trace, String stage, Supplier<T> action) {
        long start = System.nanoTime();
        try {
            return action.get();
        } finally {
            LOG.info("checkout trace={} stage={} elapsedUs={}", trace, stage,
                    TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - start));
        }
    }

    record Intent(String source, String addressId, String addressVersion, String cartVersion,
                  String productId, String skuId, Integer quantity, String benefitId) {
        Intent(String source,String addressId,String addressVersion,String cartVersion,String productId,String skuId,Integer quantity) {
            this(source,addressId,addressVersion,cartVersion,productId,skuId,quantity,null);
        }
    }

    record Shipping(String recipient, String phone, String province, String city, String district, String detail) {
    }

    record Line(String productId, String skuId, int quantity, String name, Map<String, String> specs,
                int unitPriceCent, long lineCent) {
    }

    record Promotion(String benefitId,String campaignId,String kind,String title,String ruleVersion,
                     java.time.Instant expiresAt,long subtotalCent,long discountCent) {}

    record Quote(Intent intent, Shipping shipping, List<Line> lines, long amountCent, Promotion promotion) {
        Quote(Intent intent,Shipping shipping,List<Line> lines,long amountCent) {
            this(intent,shipping,lines,amountCent,null);
        }
    }

    record Actor(long id, String token, String trace, long deadline) {
    }

    static class Failure extends RuntimeException {
        final int status;
        final String related;

        Failure(int status, String code) {
            this(status, code, null);
        }

        Failure(int status, String code, String related) {
            super(code);
            this.status = status;
            this.related = related;
        }
    }

    private final AdminTokens mall = new AdminTokens(Domain.MALL), staff = new AdminTokens(Domain.STAFF);
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper json;

    private boolean marketing;
    private boolean combinedAddress;

    record Preview(Actor actor, JsonNode book) {}

    @org.springframework.beans.factory.annotation.Autowired
    void configure(org.springframework.core.env.Environment env) {
        combinedAddress = env.getProperty("fluxcore.order.preview.combined-address-enabled", Boolean.class, false);
        marketing = env.matchesProfiles("marketing-local") && env.getProperty("fluxcore.marketing.checkout",Boolean.class,true);
    }

    Checkout(ObjectMapper json) {
        this.json = json;
    }

    Actor authenticate(HttpServletRequest request, boolean customer, String trace) {
        var actor = localActor(request, customer, trace);
        verifyActor(actor, customer);
        return actor;
    }

    Preview previewIdentity(HttpServletRequest request, String trace) {
        var actor = timed(trace, "local", () -> localActor(request, true, trace));
        if (combinedAddress) {
            return new Preview(actor, addresses(actor));
        }
        timed(trace, "me", () -> {
            verifyActor(actor, true);
            return actor;
        });
        return new Preview(actor, null);
    }

    Actor localActor(HttpServletRequest request, boolean customer, String trace) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw invalid();
        }
        var domain = customer ? Domain.MALL : Domain.STAFF;
        var token = headers.getFirst();
        var jwt = (customer ? mall : staff).verify(token.substring(7), trace);
        requireScope(jwt, domain);
        return new Actor(Long.parseLong(jwt.getSubject().substring(domain.prefix.length())), token, trace,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(6));
    }

    void verifyActor(Actor actor, boolean customer) {
        var me = get(actor, 18082, customer ? "mall/me" : "admin/me");
        if (!Long.toString(actor.id).equals(me.path("id").asText())) {
            throw invalid();
        }
        if (!customer && me.path("permissions").valueStream().noneMatch(p -> "order:read".equals(p.asText()))) {
            throw new Failure(403, "FORBIDDEN");
        }
    }

    void verifyFulfillment(Actor actor, boolean write) {
        var me = get(actor, 18082, "admin/me");
        if (!Long.toString(actor.id).equals(me.path("id").asText())) {
            throw invalid();
        }
        var permissions = me.path("permissions");
        if (permissions.valueStream().noneMatch(p -> "fulfillment:read".equals(p.asText()))
                || (write && (!"ADMIN".equals(me.path("role").asText())
                || permissions.valueStream().noneMatch(p -> "fulfillment:ship".equals(p.asText()))))) {
            throw new Failure(403, "FORBIDDEN");
        }
    }

    JsonNode get(Actor a, int port, String path) {
        long remaining = a.deadline - System.nanoTime();
        if (remaining <= 0) {
            throw unavailable();
        }
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + path))
                .timeout(Duration.ofNanos(Math.min(remaining, 2_000_000_000L))).header("X-Trace-Id", a.trace);
        if (port == 18082 || port == 18088 || port == 18087) {
            req.header("Authorization", a.token);
        }
        var job = http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = job.get(Math.min(remaining, 2_000_000_000L), TimeUnit.NANOSECONDS);
            switch (response.statusCode()) {
                case 401 -> throw invalid();
                case 403 -> throw new Failure(403, "FORBIDDEN");
                case 404 -> throw new Failure(409, port == 18087 ? "BENEFIT_INVALID" : "ITEM_CHANGED");
                case 200 -> {
                    var body = json.readTree(response.body());
                    if (body == null || !"OK".equals(body.path("code").asText()) || !body.path("data").isObject()) {
                        throw unavailable();
                    }
                    return body.get("data");
                }
                default -> throw unavailable();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException | TimeoutException | java.io.IOException e) {
            throw unavailable();
        } finally {
            if (!job.isDone()) {
                job.cancel(true);
            }
        }
    }

    private JsonNode addresses(Actor actor) {
        var book = timed(actor.trace, "addresses", () -> get(actor, 18082, "mall/addresses"));
        if (!text(book, "version").matches("0|[1-9][0-9]{0,18}") || !book.path("items").isArray()) {
            throw unavailable();
        }
        var ids = new HashSet<String>();
        for (var item : book.get("items")) {
            var id = text(item, "id");
            if (!id.matches("[1-9][0-9]{0,18}") || !ids.add(id)) {
                throw unavailable();
            }
            for (String key : List.of("recipient", "phone", "province", "city", "district", "detail")) {
                text(item, key);
            }
        }
        return book;
    }

    Quote quote(Actor actor, Intent in) {
        return quote(new Preview(actor, null), in);
    }

    Quote quote(Preview preview, Intent in) {
        var a = preview.actor();
        var book = preview.book() == null ? addresses(a) : preview.book();
        if (!in.addressVersion.equals(book.path("version").textValue())) {
            throw new Failure(409, "ADDRESS_CHANGED");
        }
        var row = book.path("items").valueStream().filter(x -> in.addressId.equals(x.path("id").textValue()))
                .findFirst().orElseThrow(() -> new Failure(409, "ADDRESS_CHANGED"));
        var shipping = new Shipping(text(row, "recipient"), text(row, "phone"), text(row, "province"),
                text(row, "city"), text(row, "district"), text(row, "detail"));
        var lines = new TreeMap<Long, Line>();
        if (in.source.equals("CART")) {
            var cart = timed(a.trace, "cart", () -> get(a, 18088, "mall/cart"));
            if (!in.cartVersion.equals(cart.path("version").textValue())) {
                throw new Failure(409, "CART_CHANGED");
            }
            for (var item : cart.path("items")) {
                if (!item.path("selected").asBoolean()) {
                    continue;
                }
                if ("UNKNOWN".equals(item.path("state").asText())) {
                    throw unavailable();
                }
                if (!"ACTIVE".equals(item.path("state").asText())) {
                    throw new Failure(409, "ITEM_CHANGED");
                }
                var line = line(text(item, "productId"), text(item, "skuId"), item.path("quantity").asInt(), text(item, "name"), item);
                if (lines.put(Long.valueOf(line.skuId), line) != null) {
                    throw unavailable();
                }
            }
        } else {
            var product = timed(a.trace, "product", () -> get(a, 18083, "mall/products/" + in.productId));
            if (!in.productId.equals(product.path("id").textValue())) {
                throw unavailable();
            }
            var sku = product.path("skus").valueStream().filter(x -> in.skuId.equals(x.path("id").textValue()))
                    .findFirst().orElseThrow(() -> new Failure(409, "ITEM_CHANGED"));
            lines.put(Long.valueOf(in.skuId), line(in.productId, in.skuId, in.quantity, text(product, "name"), sku));
        }
        if (lines.isEmpty() || lines.size() > 20) {
            throw new Failure(409, "EMPTY_SELECTION");
        }
        try (var pool = Executors.newFixedThreadPool(4, Thread.ofVirtual().factory())) {
            var jobs = new ArrayList<Future<String>>();
            for (var l : lines.values()) {
                jobs.add(pool.submit(() -> timed(a.trace, "inventory", () -> get(a, 18084,
                        "mall/products/" + l.productId + "/skus/" + l.skuId + "/availability").path("status").asText())));
            }
            for (var job : jobs) {
                switch (job.get()) {
                    case "IN_STOCK" -> {
                    }
                    case "SOLD_OUT" -> throw new Failure(409, "SOLD_OUT");
                    case "UNAVAILABLE" -> throw new Failure(409, "UNAVAILABLE_SKU");
                    default -> throw unavailable();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Failure f) {
                throw f;
            }
            throw unavailable();
        }
        var base = new Quote(in, shipping, List.copyOf(lines.values()), lines.values().stream()
                .mapToLong(Line::lineCent).reduce(0L, Math::addExact));
        if (in.benefitId == null) {
            return base;
        }
        if (!marketing || !in.benefitId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
            throw new Failure(409,"BENEFIT_INVALID");
        }
        return discounted(base,get(a,18087,"mall/marketing/benefits/"+in.benefitId));
    }

    static Quote discounted(Quote base,JsonNode benefit) {
        var in = base.intent;
        String state = text(benefit,"state");
        var expires = java.time.Instant.parse(text(benefit,"expiresAt"));
        if (!text(benefit,"benefitId").equals(in.benefitId) || !"AVAILABLE".equals(state)
                || !expires.isAfter(java.time.Instant.now())) {
            throw new Failure(409,"LOCKED".equals(state) ? "BENEFIT_LOCKED" : "BENEFIT_INVALID");
        }
        var kind = text(benefit,"kind");
        var rule = benefit.path("rule");
        long discount;
        if ("FLASH".equals(kind)) {
            if (!"DIRECT".equals(in.source) || in.quantity != 1 || !in.skuId.equals(text(rule,"skuId"))
                    || !in.productId.equals(text(rule,"productId"))) {
                throw new Failure(409,"BENEFIT_INVALID");
            }
            long sale = rule.path("saleCent").asLong();
            if (sale <= 0 || sale >= base.amountCent) {
                throw new Failure(409,"PRICE_CHANGED");
            }
            discount = base.amountCent-sale;
        } else if ("COUPON".equals(kind)) {
            long threshold = rule.path("thresholdCent").asLong();
            discount = rule.path("reductionCent").asLong();
            if (threshold <= 0 || discount <= 0 || discount > threshold) {
                throw unavailable();
            }
            if (base.amountCent < threshold) {
                throw new Failure(409,"THRESHOLD_NOT_MET");
            }
        } else {
            throw unavailable();
        }
        var promo = new Promotion(in.benefitId,text(benefit,"campaignId"),kind,text(benefit,"title"),
                text(benefit,"ruleVersion"),expires,base.amountCent,discount);
        return new Quote(in,base.shipping,base.lines,base.amountCent-discount,promo);
    }

    private static String text(JsonNode row, String key) {
        if (!row.path(key).isTextual() || row.get(key).asText().isBlank()) {
            throw unavailable();
        }
        return row.get(key).textValue();
    }

    static Line line(String product, String sku, int count, String name, JsonNode item) {
        var price = item.path("priceCent");
        if (!product.matches("[1-9][0-9]{0,18}") || !sku.matches("[1-9][0-9]{0,18}")
                || count < 1 || count > 99 || !price.isIntegralNumber() || !price.canConvertToInt()
                || price.asInt() < 0 || price.asInt() > 999999999 || !item.path("specs").isObject()) {
            throw unavailable();
        }
        Map<String, String> specs = new TreeMap<>();
        item.get("specs").properties().forEach(e -> specs.put(e.getKey(), text(item.get("specs"), e.getKey())));
        return new Line(product, sku, count, name, specs, price.asInt(), Math.multiplyExact((long) price.asInt(), count));
    }

    @Override
    public void close() {
        mall.close();
        staff.close();
        http.close();
    }
}
