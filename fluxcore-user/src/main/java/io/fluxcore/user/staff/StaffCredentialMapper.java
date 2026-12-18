package io.fluxcore.user.staff;

import org.apache.ibatis.annotations.Select;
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
public interface StaffCredentialMapper {
    @Select("""
            SELECT id, password_hash AS passwordHash, enabled, session_version AS sessionVersion
            FROM staff_account WHERE login = #{login}
            """)
    Map<String, Object> credentials(String login);

    @Select("""
            SELECT login, display_name AS displayName, role_code AS roleCode
            FROM staff_account WHERE id = #{id} AND enabled = 1 AND session_version = #{version}
            """)
    Map<String, String> currentStaff(long id, long version);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM staff_account
                          WHERE id = #{id} AND enabled = 1 AND session_version = #{version})
            """)
    boolean active(long id, long version);
}
