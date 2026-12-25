package io.fluxcore.marketing;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 映射营销发件箱扫描所需的主键与排序字段。
 *
 * <p>类型：class；源文件：GrantOutbox.java</p>
 * <p>创建时间：2026-12-25 14:28:27</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
@TableName("marketing_outbox")
class GrantOutbox {
    @TableId(value = "event_id", type = IdType.INPUT)
    private String eventId;
    private LocalDateTime dueAt;
    private String status;

    public String getEventId() { return eventId; }
    public LocalDateTime getDueAt() { return dueAt; }
    public String getStatus() { return status; }
}
