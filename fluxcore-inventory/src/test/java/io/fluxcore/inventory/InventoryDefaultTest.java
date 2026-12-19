package io.fluxcore.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确认默认模式不加载库存数据源、身份客户端或库存入口。
 *
 * <p>类型：class；源文件：InventoryDefaultTest.java</p>
 * <p>创建时间：2026-12-19 10:36:04</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@SpringBootTest
class InventoryDefaultTest {
    @Test
    void noInventoryByDefault(@Autowired ApplicationContext context) {
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(context.getBeansOfType(InventoryAccess.class).isEmpty());
        assertTrue(context.getBeansOfType(AdminInventoryController.class).isEmpty());
    }
}
