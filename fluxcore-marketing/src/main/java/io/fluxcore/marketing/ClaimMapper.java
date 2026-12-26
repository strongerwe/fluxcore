package io.fluxcore.marketing;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

/**
 * 反查超龄领取证据并读取全库排队快照。
 *
 * <p>类型：interface；源文件：ClaimMapper.java</p>
 * <p>创建时间：2026-12-26 11:55:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-26
 */
@Mapper
@Profile("marketing-local")
interface ClaimMapper extends BaseMapper<Claim> {
    record Bound(LocalDateTime acceptedAt, String claimId) {}

    record Evidence(LocalDateTime acceptedAt, String claimId, String eventId, String status, String outcome) {
        Bound key() {
            return new Bound(acceptedAt, claimId);
        }
    }

    record Summary(LocalDateTime sampledAt, long queuedCount, long overdueCount,
                   Long oldestQueuedSeconds, Long oldestOverdueSeconds) {}

    boolean hasAuditIndex();

    Bound overdueBound();

    List<Evidence> overduePage(@Param("after") Bound after, @Param("upper") Bound upper);

    Summary queueSummary();
}
