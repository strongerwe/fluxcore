package io.fluxcore.product.catalog;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.fluxcore.product.catalog.CatalogInput.Query;
import io.fluxcore.product.catalog.CatalogInput.Variant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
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
interface CatalogMapper extends BaseMapper<ProductSpuEntity> {
    record Summary(String id, String code, String name, String categoryId, String brandId, String status, long version) {}
    record Product(@JsonUnwrapped Summary summary, List<Variant> skus) {}
    record SkuRow(String id, String code, String specs, long priceCent, boolean enabled) {}
    record Card(String id, String name, String categoryName, String brandName, long minPriceCent) {}
    record PublicSku(String id, Map<String, String> specs, long priceCent) {}
    record Detail(String id, String name, String categoryName, String brandName, List<PublicSku> skus) {}
    record Page<T>(int page, int size, long total, List<T> items) {}
    record Header(String id, String name, String categoryName, String brandName) {}
    record PublicRow(String id, String specs, long priceCent) {}

    default Summary summary(long id) {
        var spu = selectById(id);
        return spu == null ? null : new Summary(spu.getId().toString(), spu.getCode(), spu.getName(),
                spu.getCategoryId().toString(), spu.getBrandId().toString(), spu.getStatus(), spu.getVersion());
    }

    List<Summary> products(@Param("q") Query q, @Param("offset") long offset);

    long count(@Param("q") Query q);

    Summary lock(long id);

    List<SkuRow> variants(long id);

    List<SkuRow> lockVariants(long id);

    long visibleCount(@Param("q") Query q);

    List<Card> visible(@Param("q") Query q, @Param("offset") long offset);

    Header header(long id);

    List<PublicRow> publicVariants(long id);
}
