package io.fluxcore.order;

import com.baomidou.mybatisplus.annotation.*;
import java.time.Instant;

/**
 * 保存一笔整单物流及签收审计事实。
 *
 * <p>类型：class；源文件：Fulfillment.java</p>
 * <p>创建时间：2026-12-30 10:00:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-30
 */
@TableName("order_fulfillment")
public class Fulfillment {
    @TableId(value = "order_id", type = IdType.INPUT)
    public Long orderId;
    public String carrier;
    public String trackingNo;
    public Instant shippedAt;
    public Long shippedBy;
    public String shipTrace;
    public Instant receivedAt;
    public Long receivedBy;
    public String receiveTrace;
}
