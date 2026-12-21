package io.fluxcore.user.staff;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Param;
import java.util.Map;

/**
 * 查询员工认证材料并独立复核会话版本。
 *
 * <p>类型：interface；源文件：StaffCredentialMapper.java</p>
 * <p>创建时间：2026-12-18 12:56:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public interface StaffCredentialMapper extends BaseMapper<StaffAccountEntity> {

    default boolean active(long id, long version) {
        return exists(Wrappers.<StaffAccountEntity>lambdaQuery()
                .eq(StaffAccountEntity::getId, id)
                .eq(StaffAccountEntity::getEnabled, true)
                .eq(StaffAccountEntity::getSessionVersion, version));
    }

    Map<String, Object> credentials(String login);

    Map<String, String> currentStaff(@Param("id") long id, @Param("version") long version);
}
