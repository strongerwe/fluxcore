package io.fluxcore.user.customer;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import java.nio.file.*;
import java.util.Properties;

/**
 * 使用独立服务身份保护内部注册、验密与会话校验入口。
 *
 * <p>类型：class；源文件：CustomerSecurity.java</p>
 * <p>创建时间：2026-12-18 15:31:41</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local & mall-local")
@MapperScan(basePackageClasses = CustomerMapper.class)
class CustomerSecurity {
    @Bean
    @Order(2)
    SecurityFilterChain internalCustomer(HttpSecurity http, @Value("${FLUXCORE_USER_SETTINGS}") String settings)
            throws Exception {
        var config = new Properties();
        try (var in = Files.newInputStream(Path.of(settings).toAbsolutePath().resolveSibling("mall/auth.properties"))) {
            config.load(in);
        }
        String hash = config.getProperty("fluxcore.mall.hash", "");
        if (!hash.matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}")) {
            throw new IllegalArgumentException("商城凭据无效");
        }
        var service = User.withUsername("fluxcore-mall-auth").password("{bcrypt}" + hash)
                .authorities("customer:verify").build();
        var provider = new DaoAuthenticationProvider(new InMemoryUserDetailsManager(service));
        String[] paths = {"/internal/customer/authenticate", "/internal/customer/session-check", "/internal/customer/register"};
        return http.securityMatcher(paths).authenticationManager(new ProviderManager(provider))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.ignoringRequestMatchers(paths))
                .authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.POST, paths).access((principal, context) ->
                        new org.springframework.security.authorization.AuthorizationDecision(
                                "127.0.0.1".equals(context.getRequest().getRemoteAddr())
                                && context.getRequest().getHeader("Origin") == null
                                && principal.get().getAuthorities().stream().anyMatch(a -> "customer:verify".equals(a.getAuthority()))))
                        .anyRequest().denyAll())
                .httpBasic(b -> b.authenticationEntryPoint((request, response, error) -> {
                    response.setHeader("WWW-Authenticate", "Basic realm=\"customer\"");
                    response.setStatus(401);
                })).build();
    }
}
