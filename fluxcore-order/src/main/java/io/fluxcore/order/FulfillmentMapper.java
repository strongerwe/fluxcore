package io.fluxcore.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.Instant;
import java.util.List;

/**
 * 按订单归属锁读履约事实并条件写入。
 *
 * <p>类型：interface；源文件：FulfillmentMapper.java</p>
 * <p>创建时间：2026-12-30 10:00:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@Mapper
public interface FulfillmentMapper extends BaseMapper<Fulfillment> {
    record Snapshot(long id, String state, Instant paidAt, String carrier, String trackingNo,
                    Instant shippedAt, Instant receivedAt) {}
    String saleState(@Param("no") String no);
    record Line(String name, String skuId, int quantity) {}
    record Summary(String orderNo, String fulfillmentState, Instant paidAt, Instant shippedAt,
                   Instant receivedAt, String status, Long amountCent, Instant createdAt,
                   String firstItemName, Integer totalQuantity,String saleState) {}

    int checkSchema();
    int saleSchema();
    Long lockOrder(@Param("no") String no, @Param("owner") Long owner);
    Snapshot lookup(@Param("no") String no, @Param("owner") Long owner, @Param("lock") boolean lock, @Param("sales") boolean sales);
    List<Line> lines(@Param("id") long id);
    List<Summary> pageRows(@Param("owner") Long owner, @Param("tab") String tab, @Param("before") long before, @Param("sales") boolean sales);
    int ship(@Param("id") long id, @Param("carrier") String carrier, @Param("tracking") String tracking,
             @Param("actor") long actor, @Param("trace") String trace);
    int receive(@Param("id") long id, @Param("actor") long actor, @Param("trace") String trace);
}
