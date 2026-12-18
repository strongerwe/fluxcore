package io.fluxcore.user.staff;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 确认默认骨架无需数据库且不注册内部认证接口。
 *
 * <p>类型：class；源文件：DefaultUserTest.java</p>
 * <p>创建时间：2026-12-18 12:57:12</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@SpringBootTest
@AutoConfigureMockMvc
class DefaultUserTest {
    @Test
    void noDatabaseRequired(@Autowired ApplicationContext context, @Autowired MockMvc mvc) throws Exception {
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(context.getBeansOfType(InternalStaffController.class).isEmpty());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
