package io.fluxcore.user.customer;

import org.apache.ibatis.annotations.*;
import java.util.Map;

/**
 * 按登录名和已验证的消费者主体查询独立目录。
 *
 * <p>类型：interface；源文件：CustomerMapper.java</p>
 * <p>创建时间：2026-12-18 15:31:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
public interface CustomerMapper {
    @Insert("""
            INSERT INTO customer_account(login, display_name, password_hash, created_at, updated_at)
            VALUES(#{login}, #{name}, #{hash}, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
            """)
    int register(String login, String name, String hash);

    @Select("SELECT id,password_hash AS hash,session_version AS version FROM customer_account WHERE login=#{login}")
    Map<String, Object> credentials(String login);

    @Select("""
            SELECT login, display_name AS displayName FROM customer_account
            WHERE id=#{id} AND enabled=1 AND session_version=#{version}
            """)
    Map<String, String> current(long id, long version);
}
