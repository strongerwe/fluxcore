package io.fluxcore.user.api.admin;

import com.zaxxer.hikari.HikariDataSource;
import io.fluxcore.common.TraceId;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 按请求记录实际借用连接的耗时并复用同一连接池。
 *
 * <p>类型：class；源文件：StaffDataSource.java</p>
 * <p>创建时间：2026-12-18 15:11:06</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local")
class StaffDataSource {
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource staffPool(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @Primary
    DataSource dataSource(HikariDataSource pool) {
        return new DelegatingDataSource(pool) {
            @Override
            public Connection getConnection() throws SQLException {
                long start = System.nanoTime();
                boolean success = false;
                try {
                    Connection connection = super.getConnection();
                    success = true;
                    return connection;
                } finally {
                    StaffTiming.finish(MDC.get(TraceId.KEY), "db.acquire", success ? "ok" : "error", start);
                }
            }
        };
    }
}
