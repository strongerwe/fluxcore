package io.fluxcore.marketing;

import com.baomidou.mybatisplus.annotation.*;
import java.time.LocalDateTime;

/**
 * 保存员工对原始发件的不可变处置决定。
 *
 * <p>类型：class；源文件：GrantDecision.java</p>
 * <p>创建时间：2026-12-28 11:49:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-28
 */
@TableName("marketing_grant_decision")
class GrantDecision {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    long staffId;
    String requestId;
    String eventId;
    String revision;
    String reasonCode;
    String decision;
    String blockReason;
    String oldStatus;
    int oldAttempts;
    String oldError;
    String traceId;
    LocalDateTime decidedAt;
}
