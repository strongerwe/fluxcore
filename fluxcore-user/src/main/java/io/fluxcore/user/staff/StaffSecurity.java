package io.fluxcore.user.staff;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 隔离内部服务认证并拒绝未显式注册的请求。
 *
 * <p>类型：class；源文件：StaffSecurity.java</p>
 * <p>创建时间：2026-12-18 12:56:09</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local")
@MapperScan(basePackageClasses = StaffCredentialMapper.class)
class StaffSecurity {
    @Bean
    InMemoryUserDetailsManager serviceAccount(@Value("${fluxcore.auth.service-hash}") String hash) {
        if (!hash.matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}")) {
            throw new IllegalArgumentException("内部服务凭据配置无效");
        }
        return new InMemoryUserDetailsManager(User.withUsername("fluxcore-auth")
                .password("{bcrypt}" + hash).authorities("staff:verify").build());
    }

    @Bean
    SecurityFilterChain internal(HttpSecurity http) throws Exception {
        String[] paths = {"/internal/staff/authenticate", "/internal/staff/session-check"};
        return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.ignoringRequestMatchers(paths))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, paths).access((principal, context) -> {
                            var request = context.getRequest();
                            boolean service = "127.0.0.1".equals(request.getRemoteAddr()) && request.getHeader("Origin") == null
                                    && principal.get().getAuthorities().stream()
                                    .anyMatch(a -> "staff:verify".equals(a.getAuthority()));
                            return new org.springframework.security.authorization.AuthorizationDecision(service);
                        })
                        .anyRequest().denyAll())
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, error) -> {
                    response.setHeader("WWW-Authenticate", "Basic realm=\"internal\"");
                    response.setStatus(401);
                }))
                .build();
    }
}
