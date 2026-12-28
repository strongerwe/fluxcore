package io.fluxcore.marketing;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

/**
 * 按员工请求号查回执并按事件读取处置历史。
 *
 * <p>类型：interface；源文件：GrantDecisionMapper.java</p>
 * <p>创建时间：2026-12-28 11:49:26</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-28
 */
@Mapper
@Profile("marketing-local")
interface GrantDecisionMapper extends BaseMapper<GrantDecision> {
    GrantDecision receipt(@Param("staff") long staff, @Param("request") String request);
    List<GrantDecision> history(@Param("event") String event);
}
