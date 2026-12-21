package io.fluxcore.inventory;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.context.annotation.Profile;

/**
 * 以主键读写余额并检查并发版本与数量边界。
 *
 * <p>类型：interface；源文件：StockMapper.java</p>
 * <p>创建时间：2026-12-19 10:28:24</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-19
 */
@Mapper
@Profile("inventory-local")
interface StockMapper extends BaseMapper<StockEntity> {
    record Row(long skuId, long productId, int onHand, int reserved, long version) {
        int available() { return onHand - reserved; }
    }

    default Row find(long id) {
        var stock = selectById(id);
        return stock == null ? null : new Row(stock.getSkuId(), stock.getProductId(),
                stock.getOnHand(), stock.getReserved(), stock.getVersion());
    }

    Row lock(long id);

    int create(Row row);

    int replace(Row row);
}
