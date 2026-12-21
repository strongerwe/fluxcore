package io.fluxcore.user.customer;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Param;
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
public interface CustomerMapper extends BaseMapper<CustomerAccountEntity> {

    default Map<String, String> current(long id, long version) {
        var account = selectOne(Wrappers.<CustomerAccountEntity>lambdaQuery()
                .select(CustomerAccountEntity::getLogin, CustomerAccountEntity::getDisplayName)
                .eq(CustomerAccountEntity::getId, id)
                .eq(CustomerAccountEntity::getEnabled, true)
                .eq(CustomerAccountEntity::getSessionVersion, version));
        return account == null ? null : Map.of("login", account.getLogin(), "displayName", account.getDisplayName());
    }

    int register(@Param("login") String login, @Param("name") String name, @Param("hash") String hash);

    Map<String, Object> credentials(String login);
}
