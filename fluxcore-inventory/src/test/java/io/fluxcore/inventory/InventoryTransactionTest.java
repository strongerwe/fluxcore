package io.fluxcore.inventory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static io.fluxcore.inventory.ReservationService.*;
import static io.fluxcore.inventory.ReservationService.Action.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 在专用 MySQL 验证并发扣减、幂等、撤权回滚及事件一致性。
 *
 * <p>类型：class；源文件：InventoryTransactionTest.java</p>
 * <p>创建时间：2026-12-19 10:29:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@SpringBootTest
@ActiveProfiles("inventory-local")
@EnabledIfEnvironmentVariable(named="FLUXCORE_ISOLATED_INVENTORY", matches="true")
class InventoryTransactionTest {
    @Autowired StockService stock;
    @Autowired ReservationService orders;
    @Autowired JdbcTemplate db;
    static final AtomicLong ids = new AtomicLong(System.currentTimeMillis()*1000);
    static final Runnable ok = () -> {};

    long init(int n) {
        long sku = ids.incrementAndGet();
        stock.write(1,"test",new StockService.Change(1,sku,UUID.randomUUID(),null,n,"建账"),ok,ok);
        return sku;
    }
    Command command(String order, Action action, Line... lines) {
        return new Command(UUID.randomUUID(),order,action,List.of(lines));
    }
    Outcome run(Command command) { return orders.execute(command,"test"); }

    @Test void receipts() {
        long sku = init(0);
        var c = new StockService.Change(1,sku,UUID.randomUUID(),1L,10,"补货");
        var result = stock.write(1,"test",c,ok,ok);
        assertEquals(result,stock.write(1,"test",c,ok,ok));
        assertEquals(result,stock.receipt(1,c.requestId()));
        assertThrows(StockProblem.class,()->stock.receipt(2,c.requestId()));
        assertThrows(StockProblem.class,()->stock.write(1,"test",
                new StockService.Change(1,sku,c.requestId(),1L,9,"改量"),ok,ok));
        for (Long version : Arrays.asList(null,1L))
            assertThrows(StockProblem.class,()->stock.write(1,"test",
                    new StockService.Change(1,sku,UUID.randomUUID(),version,1,"重复"),ok,ok));
        assertEquals(2,((List<?>)stock.movements(sku,Long.MAX_VALUE).get("items")).size());
    }

    @Test void rollbackAndLimits() {
        long sku = init(10);
        String order = ""+sku;
        run(command(order,RESERVE,new Line(sku,4)));
        for (int delta : List.of(-7,999999999))
            assertThrows(StockProblem.class,()->stock.write(1,"test",
                    new StockService.Change(1,sku,UUID.randomUUID(),2L,delta,"盘点"),ok,ok));
        var c = new StockService.Change(1,sku,UUID.randomUUID(),2L,-6,"盘点");
        assertThrows(StockProblem.class,()->stock.write(1,"test",c,ok,()->{throw new StockProblem(403,"ACCESS_DENIED");}));
        assertThrows(StockProblem.class,()->stock.receipt(1,c.requestId()));
        stock.write(1,"test",c,ok,ok);
        assertEquals("SOLD_OUT",stock.availability(sku,1));
        run(command(order,RELEASE));
        assertEquals(4,stock.balance(sku).available());
    }

    @Test void race() throws Exception {
        long sku = init(1);
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = IntStream.range(0,100).mapToObj(i->pool.submit(()->{
                gate.await();
                return run(command(sku+"-"+i,RESERVE,new Line(sku,1))).state();
            })).toList();
            gate.countDown();
            int wins=0;
            for (var f:results) if (f.get(30,TimeUnit.SECONDS).equals("RESERVED")) wins++;
            assertEquals(1,wins);
            assertEquals(1,stock.balance(sku).reserved());
            assertEquals(0,stock.balance(sku).available());
        }
    }

    @Test void atomicFailure() {
        long sku=init(5);
        var missing = command("m"+sku,RESERVE,new Line(sku,5),new Line(sku+1000000,1));
        assertEquals("REJECTED",run(missing).state());
        var order=command("f"+sku,RESERVE,new Line(sku,4));
        // 模拟事件唯一键冲突，验证此前的占用、流水与回执都被回滚。
        db.update("INSERT INTO inventory_outbox VALUES(UUID(),'ORDER',?,1,'test','{}','DEAD',UTC_TIMESTAMP(6))",order.order());
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->run(order));
        assertEquals(5,stock.balance(sku).available());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM command_receipt WHERE order_id=?",Integer.class,order.order()));
        assertEquals("1",stock.balance(sku).version());
    }

    @Test void terminalRace() throws Exception {
        long sku=init(2);
        String order="t"+sku;
        var reserve=command(order,RESERVE,new Line(sku,2));
        run(reserve);
        try (var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=pool.submit(()->run(command(order,CONFIRM)));
            var b=pool.submit(()->run(command(order,RELEASE)));
            assertEquals(1,List.of(a.get(),b.get()).stream().filter(o->o.result().equals("CONFLICT")).count());
            assertEquals(a.get().state(),b.get().state());
            assertEquals(a.get().state().equals("CONFIRMED")?0:2,stock.balance(sku).onHand());
        }
        run(reserve);
        assertEquals(0,stock.balance(sku).reserved());
        assertEquals("3",stock.balance(sku).version());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM inventory_outbox WHERE aggregate_id=? AND aggregate_type='ORDER'",Integer.class,order));
    }

    @Test void ordering() {
        long sku=init(4);
        String order="a"+sku;
        var release=command(order,RELEASE);
        run(release);
        assertEquals("CONFLICT",run(command(order,RESERVE,new Line(sku,4))).result());
        assertThrows(StockProblem.class,()->run(new Command(release.id(),order,CONFIRM,List.of())));
        var confirm=command("b"+sku,CONFIRM);
        assertThrows(StockProblem.class,()->run(confirm));
        run(command(confirm.order(),RESERVE,new Line(sku,2)));
        assertEquals("CONFIRMED",run(confirm).state());
        assertEquals("CONFIRMED",run(command(confirm.order(),CONFIRM)).state());
        assertEquals(2,stock.balance(sku).onHand());
    }
}
