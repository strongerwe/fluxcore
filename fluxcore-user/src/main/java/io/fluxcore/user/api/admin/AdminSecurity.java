package io.fluxcore.user.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.common.ApiResponse;
import io.fluxcore.common.ApiError;
import io.fluxcore.common.TraceId;
import io.fluxcore.security.AdminFailure;
import io.fluxcore.security.AdminTokens;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.util.Collections;

/**
 * 隔离员工Bearer令牌与内部服务身份并校验后台接口权限。
 *
 * <p>类型：class；源文件：AdminSecurity.java</p>
 * <p>创建时间：2026-12-18 13:20:13</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local")
class AdminSecurity {
    @Bean
    @Order(1)
    SecurityFilterChain adminChain(HttpSecurity http, AdminAuthentication authentication, ObjectMapper json)
            throws Exception {
        return chain(http, authentication, json, false);
    }

    @Bean
    @Profile("mall-local")
    @Order(3)
    SecurityFilterChain mallChain(HttpSecurity http, io.fluxcore.user.customer.MallAuthentication authentication,
                                  ObjectMapper json) throws Exception {
        return chain(http, authentication, json, true);
    }

    private SecurityFilterChain chain(HttpSecurity http, org.springframework.security.authentication.AuthenticationManager authentication,
                                      ObjectMapper json, boolean mall) throws Exception {
        var bearer = new DefaultBearerTokenResolver();
        AuthenticationEntryPoint errors = (request, response, error) -> {
            var failure = AdminFailure.from(error, request.getHeader("Authorization") != null,
                    mall ? AdminTokens.Domain.MALL : AdminTokens.Domain.STAFF);
            response.setStatus(failure.status());
            response.setContentType("application/json");
            response.setHeader("Cache-Control", "no-store");
            if (failure.challenge() != null) {
                response.setHeader("WWW-Authenticate", failure.challenge());
            }
            json.writeValue(response.getOutputStream(),
                    ApiResponse.failure(failure.error(), (String) request.getAttribute(TraceId.KEY)));
        };
        String staff = "/api/admin/staff";
        if (mall) {
            http.securityMatcher("/api/mall/me", "/api/mall/addresses", "/api/mall/addresses/**");
        } else {
            http.securityMatcher("/api/admin/me", staff, staff + "/*/profile", staff + "/*/role", staff + "/*/status");
        }
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(auth -> {
                    if (mall) {
                        auth.requestMatchers("/api/mall/addresses", "/api/mall/addresses/**").hasAuthority("customer:self")
                                .requestMatchers(HttpMethod.GET, "/api/mall/me").hasAuthority("customer:self")
                                .anyRequest().denyAll();
                        return;
                    }
                    auth.requestMatchers(HttpMethod.GET, "/api/admin/me")
                        .hasAuthority("self:read")
                        .requestMatchers(HttpMethod.GET, staff).hasAuthority("staff:read")
                        .requestMatchers(HttpMethod.POST, staff).hasAuthority("staff:create")
                        .requestMatchers(HttpMethod.PUT, staff + "/*/profile").hasAuthority("staff:edit")
                        .requestMatchers(HttpMethod.PUT, staff + "/*/role").hasAuthority("staff:role")
                        .requestMatchers(HttpMethod.PUT, staff + "/*/status").hasAuthority("staff:status")
                        .anyRequest().denyAll();
                })
                .exceptionHandling(config -> config.authenticationEntryPoint(errors)
                        .accessDeniedHandler((request, response, error) -> {
                            response.setStatus(403);
                            response.setContentType("application/json");
                            response.setHeader("Cache-Control", "no-store");
                            json.writeValue(response.getOutputStream(), ApiResponse.failure(ApiError.ACCESS_DENIED,
                                    (String) request.getAttribute(TraceId.KEY)));
                        }))
                .oauth2ResourceServer(server -> server.authenticationManagerResolver(request -> authentication)
                        .authenticationEntryPoint(errors)
                        .bearerTokenResolver(request -> {
                            if (!"127.0.0.1".equals(request.getRemoteAddr()) || Collections.list(request.getHeaders("Authorization")).size() > 1) {
                                throw AdminTokens.invalid();
                            }
                            return bearer.resolve(request);
                        }))
                .build();
    }
}
