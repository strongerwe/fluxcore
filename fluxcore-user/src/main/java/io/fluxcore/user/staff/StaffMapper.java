package io.fluxcore.user.staff;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * 按主键锁定人员并在同一连接写入账号与审计。
 *
 * <p>类型：interface；源文件：StaffMapper.java</p>
 * <p>创建时间：2026-12-18 14:33:32</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public interface StaffMapper {
    record Person(String id, String login, String displayName, String role, boolean enabled,
                  long rowVersion, Instant createdAt, Instant updatedAt) {}

    record Operator(String role, boolean enabled, long sessionVersion) {}

    String PERSON = "SELECT id, login, display_name, role_code, enabled, row_version, created_at, updated_at FROM staff_account ";
    String FILTER = "<if test='login != null'> WHERE login = #{login} </if>";

    @Select("<script>SELECT COUNT(*) FROM staff_account " + FILTER + "</script>")
    long count(String login);

    @Select("<script>" + PERSON + FILTER + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Person> page(String login, int size, long offset);

    @Select(PERSON + "WHERE id = #{id}")
    Person find(long id);

    @Select(PERSON + "WHERE id = #{id} FOR UPDATE")
    Person lockTarget(long id);

    @Select("SELECT role_code, enabled, session_version FROM staff_account WHERE id = #{id} FOR UPDATE")
    Operator lockOperator(long id);

    @Insert("""
            INSERT INTO staff_account(login, display_name, password_hash, role_code, created_at, updated_at)
            VALUES (#{login}, #{name}, #{hash}, #{role}, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
            """)
    int insert(String login, String name, String hash, String role);

    @Select("SELECT id FROM staff_account WHERE login = #{login}")
    long idOf(String login);

    @Update("""
            UPDATE staff_account SET display_name = #{name}, role_code = #{role}, enabled = #{enabled},
                session_version = session_version + #{revoke}, row_version = row_version + 1,
                updated_at = UTC_TIMESTAMP(3)
            WHERE id = #{id} AND row_version = #{version}
            """)
    int update(long id, long version, String name, String role, boolean enabled, int revoke);

    @Insert("""
            INSERT INTO staff_audit(actor_id, target_id, action, before_state, after_state, trace_id, created_at)
            VALUES (#{actor}, #{target}, #{action}, #{before,jdbcType=VARCHAR}, #{after}, #{trace}, UTC_TIMESTAMP(3))
            """)
    int audit(long actor, long target, String action, String before, String after, String trace);
}
