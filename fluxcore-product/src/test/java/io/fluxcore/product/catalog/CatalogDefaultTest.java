package io.fluxcore.product.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确认默认模式不加载商品数据源、身份客户端或商品入口。
 *
 * <p>类型：class；源文件：CatalogDefaultTest.java</p>
 * <p>创建时间：2026-12-18 17:27:56</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
class CatalogDefaultTest {
    @Test
    void noCatalogByDefault(@Autowired ApplicationContext context) {
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(context.getBeansOfType(CatalogAccess.class).isEmpty());
        assertTrue(context.getBeansOfType(CatalogController.class).isEmpty());
    }
}
