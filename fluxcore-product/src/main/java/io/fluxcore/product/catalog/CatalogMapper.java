package io.fluxcore.product.catalog;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.fluxcore.product.catalog.CatalogInput.Query;
import io.fluxcore.product.catalog.CatalogInput.Variant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

import java.util.List;
import java.util.Map;

/**
 * 查询商品聚合和商城公开投影，先按款分页再计算启用规格最低价。
 *
 * <p>类型：interface；源文件：CatalogMapper.java</p>
 * <p>创建时间：2026-12-18 17:23:15</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Mapper
@Profile("product-local")
interface CatalogMapper {
    record Summary(String id, String code, String name, String categoryId, String brandId, String status, long version) {}
    record Product(@JsonUnwrapped Summary summary, List<Variant> skus) {}
    record SkuRow(String id, String code, String specs, long priceCent, boolean enabled) {}
    record Card(String id, String name, String categoryName, String brandName, long minPriceCent) {}
    record PublicSku(String id, Map<String, String> specs, long priceCent) {}
    record Detail(String id, String name, String categoryName, String brandName, List<PublicSku> skus) {}
    record Page<T>(int page, int size, long total, List<T> items) {}

    String SUMMARY = "SELECT id,code,name,category_id,brand_id,status,version FROM product_spu ";
    String FILTER = " WHERE (#{q.code} IS NULL OR code=#{q.code}) AND (#{q.keyword} IS NULL OR INSTR(name,#{q.keyword})>0) ";
    String LIMIT = " ORDER BY id DESC LIMIT #{q.size} OFFSET #{offset}";
    String VISIBLE = """
            FROM product_spu p
            JOIN category c ON c.id=p.category_id AND c.enabled=1
            JOIN brand b ON b.id=p.brand_id AND b.enabled=1
            WHERE p.status='ONLINE'
              AND EXISTS (SELECT 1 FROM product_sku k WHERE k.spu_id=p.id AND k.enabled=1)
            """;
    String SEARCH = " AND (#{q.keyword} IS NULL OR INSTR(p.name,#{q.keyword})>0) ";
    String PUBLIC = "SELECT p.id,p.name,c.name categoryName,b.name brandName " + VISIBLE;

    @Select(SUMMARY + FILTER + LIMIT)
    List<Summary> products(@Param("q") Query q, @Param("offset") long offset);

    @Select("SELECT COUNT(*) FROM product_spu" + FILTER)
    long count(@Param("q") Query q);

    @Select(SUMMARY + "WHERE id=#{id}")
    Summary summary(long id);

    @Select(SUMMARY + "WHERE id=#{id} FOR UPDATE")
    Summary lock(long id);

    @Select("SELECT id,code,specs,price_cent,enabled FROM product_sku WHERE spu_id=#{id} ORDER BY id")
    List<SkuRow> variants(long id);

    @Select("SELECT id,code,specs,price_cent,enabled FROM product_sku WHERE spu_id=#{id} ORDER BY id FOR UPDATE")
    List<SkuRow> lockVariants(long id);

    @Select("SELECT COUNT(*) " + VISIBLE + SEARCH)
    long visibleCount(@Param("q") Query q);

    @Select("SELECT v.id,v.name,v.categoryName,v.brandName,MIN(s.price_cent) minPriceCent FROM ("
            + PUBLIC + SEARCH + " ORDER BY p.id DESC LIMIT #{q.size} OFFSET #{offset}) v "
            + "JOIN product_sku s ON s.spu_id=v.id AND s.enabled=1 "
            + "GROUP BY v.id,v.name,v.categoryName,v.brandName ORDER BY v.id DESC")
    List<Card> visible(@Param("q") Query q, @Param("offset") long offset);

    record Header(String id, String name, String categoryName, String brandName) {}

    @Select(PUBLIC + " AND p.id=#{id}")
    Header header(long id);

    @Select("SELECT id,specs,price_cent FROM product_sku WHERE spu_id=#{id} AND enabled=1 ORDER BY id")
    List<PublicRow> publicVariants(long id);

    record PublicRow(String id, String specs, long priceCent) {}
}
