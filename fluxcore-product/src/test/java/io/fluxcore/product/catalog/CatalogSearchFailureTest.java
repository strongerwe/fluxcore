package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证搜索依赖异常触发商城降级，基础商品入口与参数校验仍然有效。
 *
 * <p>类型：class；源文件：CatalogSearchFailureTest.java</p>
 * <p>创建时间：2026-12-23 14:42:52</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-23
 */
class CatalogSearchFailureTest {
    @Test
    void dependencyFailureAllowsFallbackButDoesNotHideBadInput() {
        var search = mock(ProductSearch.class);
        var catalog = mock(CatalogService.class);
        var controller = new CatalogController(search, catalog, mock(CatalogAccess.class), new ObjectMapper());
        var req = new MockHttpServletRequest("GET", "/api/mall/search/products");
        when(search.search(anyMap())).thenThrow(new IllegalStateException(new java.net.ConnectException()))
                .thenThrow(new IllegalArgumentException());
        var response = controller.handle(req, "drill");
        assertEquals(503, response.getStatusCode().value());
        var error = assertInstanceOf(ApiResponse.class, response.getBody());
        assertEquals("DEPENDENCY_UNAVAILABLE", error.code());
        assertEquals("drill", error.traceId());
        assertEquals(400, controller.handle(req, "drill").getStatusCode().value());
        verifyNoInteractions(catalog);
        var basic = new MockHttpServletRequest("GET", "/api/mall/products");
        assertEquals(200, controller.handle(basic, "basic").getStatusCode().value());
        verify(catalog).visible(any());
    }
}
