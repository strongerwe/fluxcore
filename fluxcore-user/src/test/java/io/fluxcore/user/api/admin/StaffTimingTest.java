package io.fluxcore.user.api.admin;

import com.zaxxer.hikari.HikariDataSource;
import io.fluxcore.common.TraceId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证连接获取与查询失败分开记录且不泄露异常内容。
 *
 * <p>类型：class；源文件：StaffTimingTest.java</p>
 * <p>创建时间：2026-12-18 15:11:35</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@ExtendWith(OutputCaptureExtension.class)
class StaffTimingTest {
    @Test
    void distinguishesFailuresAndRecovery(CapturedOutput output) throws Exception {
        var pool = mock(HikariDataSource.class);
        var db = new StaffDataSource().dataSource(pool);
        var failure = new SQLException("private-connection");
        var connection = mock(Connection.class);
        when(pool.getConnection()).thenThrow(failure).thenReturn(connection);
        try (var ignored = MDC.putCloseable(TraceId.KEY, "timing-test")) {
            assertSame(failure, assertThrows(SQLException.class, db::getConnection));
            assertSame(connection, db.getConnection());
            var queryError = new IllegalStateException("private-query");
            assertSame(queryError, assertThrows(IllegalStateException.class,
                    () -> StaffTiming.query("db.page", () -> { throw queryError; })));
            assertEquals("ok", StaffTiming.query("db.page", () -> "ok"));
        }
        for (var stage : new String[]{"db.acquire", "db.page"}) {
            for (var result : new String[]{"ok", "error"}) {
                assertTrue(output.getAll().contains("traceId=timing-test stage=" + stage
                        + " result=" + result + " elapsedMs="));
            }
        }
        assertFalse(output.getAll().contains("private-"));
        verify(pool, times(2)).getConnection();
    }
}
