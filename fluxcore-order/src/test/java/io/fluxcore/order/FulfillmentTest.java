package io.fluxcore.order;

import io.fluxcore.order.Checkout.*;
import io.fluxcore.order.FulfillmentService.Parcel;
import org.apache.ibatis.annotations.Mapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 在专用 MySQL 库验证订单资格、并发裁决和收货归属。
 *
 * <p>类型：class；源文件：FulfillmentTest.java</p>
 * <p>创建时间：2026-12-30 10:03:44</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@EnabledIfEnvironmentVariable(named="FLUXCORE_FULFILLMENT_TEST", matches="isolated")
@SpringBootTest(classes=FulfillmentTest.Config.class, webEnvironment=SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles({"order-local","payment-local","fulfillment-local"})
class FulfillmentTest {
    @Configuration
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses=FulfillmentMapper.class, annotationClass=Mapper.class)
    @Import({OrderStore.class,FulfillmentService.class})
    static class Config {
        @Bean
        Checkout auth() {
            return mock(Checkout.class);
        }
    }

    @Autowired JdbcTemplate db;
    @Autowired FulfillmentService service;
    @Autowired Checkout auth;
    private final Actor staff = new Actor(7,"","staff",Long.MAX_VALUE);
    private final Actor buyer = new Actor(8,"","buyer",Long.MAX_VALUE);

    private String create() {
        var id = UUID.randomUUID().toString();
        String no = "FC" + id.replace("-","").toUpperCase(Locale.ROOT);
        db.update("""
                INSERT INTO trade_order(order_no,preview_id,customer_id,source,shipping,amount_cent,status,
                 stock_state,payment_state,payment_no,paid_at,created_at,updated_at)
                VALUES(?,?,8,'DIRECT','{}',0,'PAID','CONFIRMED','SUCCEEDED',?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """,no,id,no);
        db.update("""
                INSERT INTO order_line SELECT id,1,1,'sample','{}',0,1,0 FROM trade_order WHERE order_no=?
                """,no);
        return no;
    }

    @BeforeEach
    void isolated() {
        assertEquals("fulfillment_test",db.queryForObject("SELECT DATABASE()",String.class));
        reset(auth);
    }

    @Test
    void flow() throws Exception {
        var no = create();
        var other = create();
        var parcel = new Parcel("SF",no.toLowerCase(Locale.ROOT));
        assertEquals(no,parcel.trackingNo());
        assertThrows(Failure.class, () -> new Parcel("SF","ABC"));
        assertEquals(409,assertThrows(Failure.class, () -> service.receive(buyer,no)).status);
        db.update("UPDATE trade_order SET stock_state='RESERVED' WHERE order_no=?",no);
        assertEquals("PROCESSING",service.detail(null,no).get("fulfillmentState"));
        assertThrows(Failure.class, () -> service.ship(staff,no,parcel));
        db.update("UPDATE trade_order SET stock_state='CONFIRMED',promotion=JSON_OBJECT('kind','COUPON','title','test','benefitId','b','campaignId','c'),benefit_state='REDEEMING' WHERE order_no=?",no);
        assertThrows(Failure.class, () -> service.ship(staff,no,parcel));
        db.update("UPDATE trade_order SET benefit_state='REDEEMED' WHERE order_no=?",no);
        assertEquals("READY",service.detail(null,no).get("fulfillmentState"));
        doThrow(new Failure(403,"FORBIDDEN")).when(auth).verifyFulfillment(staff,true);
        assertEquals(403,assertThrows(Failure.class, () -> service.ship(staff,no,parcel)).status);
        reset(auth);
        assertFalse(service.detail(null,no).containsKey("shipping"));
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> send = () -> service.ship(staff,no,parcel).status();
            var results = pool.invokeAll(List.of(send,send));
            assertEquals(Set.of(201,200), Set.of(results.get(0).get(),results.get(1).get()));
        }
        assertEquals("TRACKING_CONFLICT",assertThrows(Failure.class, () -> service.ship(staff,other,parcel)).getMessage());
        assertThrows(Failure.class, () -> service.ship(staff,no,new Parcel("JD",no)));
        assertEquals(404,assertThrows(Failure.class, () -> service.receive(staff,no)).status);
        assertEquals(404,assertThrows(Failure.class, () -> service.detail(staff.id(),no)).status);
        assertEquals("SHIPPED",service.detail(null,no).get("fulfillmentState"));
        assertThrows(RuntimeException.class, () -> service.receive(new Actor(8,"","x".repeat(80),0),no));
        assertEquals("SHIPPED",service.detail(null,no).get("fulfillmentState"));
        var done = service.receive(buyer,no);
        assertEquals(done,service.receive(buyer,no));
        assertEquals("RECEIVED",service.detail(null,no).get("fulfillmentState"));
        assertEquals(2,((List<?>)service.detail(8L,no).get("timeline")).size());
        assertEquals(200,service.ship(staff,no,parcel).status());
    }

    @Test
    void latePaymentAndStockReviewNeverPermitNewActions() {
        String no = create();
        var parcel = new Parcel("YTO", no);
        db.update("UPDATE trade_order SET status='CLOSED',payment_state='REVIEW',stock_state='RELEASED' WHERE order_no=?", no);
        assertEquals("REVIEW",service.detail(null,no).get("fulfillmentState"));
        assertThrows(Failure.class, () -> service.ship(staff,no,parcel));
        assertNull(service.detail(8L,no).get("shipment"));

        String shipped = create();
        service.ship(staff,shipped,parcel);
        db.update("UPDATE trade_order SET stock_review=true WHERE order_no=?",shipped);
        assertThrows(Failure.class, () -> service.receive(buyer,shipped));
        var detail = service.detail(8L,shipped);
        assertEquals("REVIEW",detail.get("fulfillmentState"));
        assertNotNull(detail.get("shipment"));
        assertEquals(1,((List<?>)detail.get("timeline")).size());
    }

    @Test
    void authorizationRecheckedAfterOrderLock() throws Exception {
        String no = create();
        var revoked = new java.util.concurrent.atomic.AtomicBoolean(false);
        var started = new CountDownLatch(1);
        doAnswer(call -> {
            if (revoked.get()) {
                throw new Failure(403,"FORBIDDEN");
            }
            return null;
        }).when(auth).verifyFulfillment(staff,true);
        try (var pool = Executors.newSingleThreadExecutor();
             var conn = Objects.requireNonNull(db.getDataSource()).getConnection()) {
            conn.setAutoCommit(false);
            try (var lock = conn.prepareStatement("SELECT id FROM trade_order WHERE order_no=? FOR UPDATE")) {
                lock.setString(1,no);
                assertTrue(lock.executeQuery().next());
                var attempt = pool.submit(() -> {
                    auth.verifyFulfillment(staff,true);
                    started.countDown();
                    return service.ship(staff,no,new Parcel("JD",no));
                });
                assertTrue(started.await(2,TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> attempt.get(150,TimeUnit.MILLISECONDS));
                verify(auth,times(1)).verifyFulfillment(staff,true);
                revoked.set(true);
                conn.commit();
                var failure = assertThrows(ExecutionException.class, () -> attempt.get(3,TimeUnit.SECONDS));
                assertEquals(403,assertInstanceOf(Failure.class,failure.getCause()).status);
                assertEquals("READY",service.detail(null,no).get("fulfillmentState"));
            } finally {
                conn.rollback();
            }
        }
    }

    @Test
    void pages() {
        for (int i=0; i<41; i++) {
            create();
        }
        var first = service.page(null,"READY",null);
        assertEquals(20,first.items().size());
        var more = service.page(null,"READY",first.nextCursor());
        assertEquals(20,more.items().size());
        assertTrue(Collections.disjoint(first.items(),more.items()));
        assertEquals(20,service.page(8L,"ALL",null).items().size());
        assertTrue(service.page(9L,"ALL",null).items().isEmpty());
        assertThrows(Failure.class, () -> service.page(9L,"ALL",first.nextCursor()));
    }
}
