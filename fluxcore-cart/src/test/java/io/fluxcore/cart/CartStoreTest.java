package io.fluxcore.cart;

import io.fluxcore.mall.PrivateEndpoint.Problem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.fluxcore.cart.CartStore.Action.*;

/**
 * 在隔离 MySQL 验证首次加购竞争、回滚、整车上限和清空后重放。
 *
 * <p>类型：class；源文件：CartStoreTest.java</p>
 * <p>创建时间：2026-12-20 21:16:55</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-20
 */
@SpringBootTest
@ActiveProfiles("cart-local")
@EnabledIfEnvironmentVariable(named="FLUXCORE_DAY3_TEST",matches="isolated")
class CartStoreTest {
    @Autowired CartStore store;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;

    @Test
    void concurrentFirstWriteAndRollback() throws Exception {
        assertEquals("day3_cart_test",db.queryForObject("SELECT DATABASE()",String.class));
        long id = ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE);
        var item = new CartStore.Item(1,2,2,true);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var gate = new CyclicBarrier(4);
            Callable<Integer> add = () -> {
                gate.await(5,TimeUnit.SECONDS);
                try { store.change(id,0,ADD,item); return 1; }
                catch (Problem e) { assertEquals("VERSION_CONFLICT",e.getMessage()); return 0; }
            };
            int wins = 0;
            for (var f : pool.invokeAll(java.util.Collections.nCopies(4,add))) {
                wins += f.get();
            }
            assertEquals(1,wins);
        }
        tx.executeWithoutResult(status -> {
            store.change(id,1,REMOVE,item);
            status.setRollbackOnly();
        });
        assertEquals(2,store.read(id).items().getFirst().quantity());
        store.change(id,1,REMOVE,item);
        assertThrows(Problem.class,()->store.change(id,0,ADD,item));
        assertEquals("2",store.version(id));
        for (int i=0;i<20;i++) {
            store.change(id,i+2,ADD,new CartStore.Item(i+1,i+1,1,true));
        }
        assertEquals("LIMIT_EXCEEDED",assertThrows(Problem.class,()->store.change(id,22,ADD,
                new CartStore.Item(21,21,1,true))).getMessage());
        assertEquals("22",store.version(id));
    }
}
