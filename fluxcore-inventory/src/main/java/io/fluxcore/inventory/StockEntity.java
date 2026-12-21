package io.fluxcore.inventory;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;

/**
 * 映射按 SKU 管理的库存余额和并发版本。
 *
 * <p>类型：class；源文件：StockEntity.java</p>
 * <p>创建时间：2026-12-21 13:51:30</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
@TableName("stock")
public class StockEntity {
    @TableId(value = "sku_id", type = IdType.INPUT)
    private Long skuId;
    private Long productId;
    private Integer onHand;
    private Integer reserved;
    private Long version;
    @TableField(select = false)
    private Instant updatedAt;

    public Long getSkuId() {
        return skuId;
    }

    public void setSkuId(Long skuId) {
        this.skuId = skuId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public Integer getOnHand() {
        return onHand;
    }

    public void setOnHand(Integer onHand) {
        this.onHand = onHand;
    }

    public Integer getReserved() {
        return reserved;
    }

    public void setReserved(Integer reserved) {
        this.reserved = reserved;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
