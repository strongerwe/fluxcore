package io.fluxcore.user.staff;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Param;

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
public interface StaffMapper extends BaseMapper<StaffAccountEntity> {
    record Person(String id, String login, String displayName, String role, boolean enabled,
                  long rowVersion, Instant createdAt, Instant updatedAt) {}

    record Operator(String role, boolean enabled, long sessionVersion) {}

    default long count(String login) {
        return selectCount(Wrappers.<StaffAccountEntity>lambdaQuery()
                .eq(login != null, StaffAccountEntity::getLogin, login));
    }

    default long idOf(String login) {
        return selectOne(Wrappers.<StaffAccountEntity>lambdaQuery()
                .select(StaffAccountEntity::getId)
                .eq(StaffAccountEntity::getLogin, login)).getId();
    }

    List<Person> page(@Param("login") String login, @Param("size") int size, @Param("offset") long offset);

    Person find(long id);

    Person lockTarget(long id);

    Operator lockOperator(long id);

    int insertStaff(
            @Param("login") String login,
            @Param("name") String name,
            @Param("hash") String hash,
            @Param("role") String role);

    int updateStaff(
            @Param("id") long id,
            @Param("version") long version,
            @Param("name") String name,
            @Param("role") String role,
            @Param("enabled") boolean enabled,
            @Param("revoke") int revoke);

    int audit(
            @Param("actor") long actor,
            @Param("target") long target,
            @Param("action") String action,
            @Param("before") String before,
            @Param("after") String after,
            @Param("trace") String trace);
}
