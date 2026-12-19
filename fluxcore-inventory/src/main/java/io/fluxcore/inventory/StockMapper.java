package io.fluxcore.inventory;

import org.apache.ibatis.annotations.*;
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
interface StockMapper {
    record Row(long skuId, long productId, int onHand, int reserved, long version) {
        int available() { return onHand - reserved; }
    }

    String READ = "SELECT sku_id,product_id,on_hand,reserved,version FROM stock WHERE sku_id=#{id}";

    @Select(READ)
    Row find(long id);

    @Select(READ + " FOR UPDATE")
    Row lock(long id);

    @Insert("INSERT INTO stock VALUES(#{skuId},#{productId},#{onHand},0,1,UTC_TIMESTAMP(6))")
    int create(Row row);

    @Update("""
            UPDATE stock SET on_hand=#{onHand}, reserved=#{reserved}, version=#{version}, updated_at=UTC_TIMESTAMP(6)
            WHERE sku_id=#{skuId} AND product_id=#{productId} AND version=#{version}-1
              AND #{reserved} BETWEEN 0 AND #{onHand} AND #{onHand} <= 999999999
            """)
    int replace(Row row);
}
