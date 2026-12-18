package io.fluxcore.product.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.fluxcore.product.catalog.CatalogInput.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证规格规范化、整分金额和分页参数的输入边界。
 *
 * <p>类型：class；源文件：CatalogInputTest.java</p>
 * <p>创建时间：2026-12-18 17:24:47</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
class CatalogInputTest {
    @Test
    void keysAreCanonicalAndLengthDelimited() {
        assertArrayEquals(new byte[]{0,1,97,0,1,98}, specKey(Map.of("a","b")));
        assertFalse(java.util.Arrays.equals(specKey(Map.of("a", "bc")), specKey(Map.of("ab","c"))));
        assertEquals(588, specKey(Map.of("😀".repeat(16), "😀".repeat(32),
                "😁".repeat(16), "😁".repeat(32), "😂".repeat(16), "😂".repeat(32))).length);
    }

    @Test
    void rejectsAmbiguousOrInvalidInput() throws Exception {
        var json = new ObjectMapper();
        var body = json.readTree("""
                {"name":"测试","code":"S1","categoryId":"1","brandId":"2","skus":[
                {"code":"A1","specs":{"色":"é"},"priceCent":19900,"enabled":true},
                {"code":"A2","specs":{"色":" é "},"priceCent":22900,"enabled":true}]}
                """);
        assertThrows(CatalogProblem.class, () -> change(body, true));
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) body.get("skus").get(1);
        row.set("specs", json.readTree("{\"色\":\"绿\"}"));
        assertEquals(2, change(body, true).variants().size());
        for (String bad : new String[]{"0","-1","1000000000","1.5","\"100\"","true"}) {
            row.set("priceCent", json.readTree(bad));
            assertThrows(CatalogProblem.class, () -> change(body, true));
        }
        assertThrows(CatalogProblem.class, () -> query(Map.of("code", new String[]{"S1"}), true));
        assertThrows(CatalogProblem.class, () -> query(Map.of("page", new String[]{"1","2"}), false));
        assertThrows(CatalogProblem.class, () -> id("9223372036854775808"));
        assertEquals(107374182300L, query(Map.of("page",new String[]{"2147483647"},
                "size",new String[]{"50"}), true).getOffset());
    }
}
