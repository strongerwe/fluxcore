package io.fluxcore.marketing;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 映射营销领取扫描所需的主键与排序字段。
 *
 * <p>类型：class；源文件：Claim.java</p>
 * <p>创建时间：2026-12-26 11:55:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-26
 */
@TableName("claim")
class Claim {
    @TableId(value = "id", type = IdType.INPUT)
    private String id;
    private LocalDateTime acceptedAt;
    private String state;

    public String getId() { return id; }
    public LocalDateTime getAcceptedAt() { return acceptedAt; }
    public String getState() { return state; }
}
