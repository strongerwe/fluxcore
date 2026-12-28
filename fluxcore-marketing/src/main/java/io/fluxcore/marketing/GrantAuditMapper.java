package io.fluxcore.marketing;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

/**
 * 按发送状态和稳定游标读取营销发放证据。
 *
 * <p>类型：interface；源文件：GrantAuditMapper.java</p>
 * <p>创建时间：2026-12-25 14:28:27</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-25
 */
@Mapper
@Profile("marketing-local")
interface GrantAuditMapper extends BaseMapper<GrantOutbox> {
    record Key(LocalDateTime dueAt, String eventId) {}

    record Row(LocalDateTime dueAt, String eventId, String claimId, long ageSeconds, String outcome) {
        Key key() {
            return new Key(dueAt, eventId);
        }
    }

    Key upperBound(@Param("status") String status);

    List<Row> inspectPage(@Param("status") String status, @Param("after") Key after,
                          @Param("upper") Key upper);

    record Evidence(String eventId, String claimId, String campaignId, String status, int attempts,
                    LocalDateTime dueAt, String lastError, String outcome, LocalDateTime acceptedAt,
                    boolean inboxPresent, boolean benefitPresent, LocalDateTime sampledAt, String revision,
                    boolean alreadyAccepted, boolean leased, boolean validCampaign, boolean validVersion) {}

    List<Evidence> messages(@Param("status") String status, @Param("before") Key before, @Param("limit") int limit);
    Evidence detail(@Param("event") String event, @Param("lock") boolean lock);
    String lockCampaign(@Param("id") String id);
    String lockClaim(@Param("id") String id);
    String lockEvent(@Param("id") String id);
    Long lockConflicts(@Param("id") String id);
    int resume(@Param("id") String id, @Param("attempts") int attempts);
}
