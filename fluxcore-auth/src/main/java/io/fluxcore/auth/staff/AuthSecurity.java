package io.fluxcore.auth.staff;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.oauth2.server.authorization.authentication.ClientSecretAuthenticationProvider;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.settings.*;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.*;
import org.springframework.web.filter.CorsFilter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static io.fluxcore.auth.staff.SessionPages.*;

/**
 * 登记后台公开客户端和内省服务身份并划分协议与登录过滤链。
 *
 * <p>类型：class；源文件：AuthSecurity.java</p>
 * <p>创建时间：2026-12-18 13:06:22</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Configuration(proxyBeanMethods = false)
@Profile("staff-local")
@EnableScheduling
class AuthSecurity {
    private final Realm realm;

    AuthSecurity(Realm realm) {
        this.realm = realm;
    }

    @Bean
    @Profile("!mall-context")
    static Realm employeeRealm() {
        return Realm.ADMIN;
    }

    @Bean
    AuthorizationServerSettings serverSettings() {
        return AuthorizationServerSettings.builder().issuer(realm.issuer()).build();
    }

    @Bean
    RegisteredClientRepository clients(@Value("${fluxcore.introspection-hash}") String hash) {
        if (!hash.matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}")) {
            throw new IllegalArgumentException("内省凭据配置无效");
        }
        var browser = RegisteredClient.withId(realm.site() + "-web")
                .clientId(realm.client()).clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .scope("openid").scope(realm.scope()).redirectUri(realm.callback()).postLogoutRedirectUri(realm.origin() + "/signed-out")
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
                .tokenSettings(TokenSettings.builder().authorizationCodeTimeToLive(Duration.ofSeconds(60))
                        .accessTokenTimeToLive(Duration.ofMinutes(10)).build()).build();
        // 只在内省端点接受 Basic。换码入口拒绝所有机器客户端及 client_credentials。
        var user = RegisteredClient.withId("user-service").clientId(realm.service("user"))
                .clientSecret("{bcrypt}" + hash).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).build();
        return new InMemoryRegisteredClientRepository(browser, user);
    }

    @Bean
    JWKSource<SecurityContext> signingKey() throws Exception {
        var key = new RSAKeyGenerator(3072).keyID(UUID.randomUUID().toString()).generate();
        var keys = new JWKSet(key);
        return (selector, context) -> selector.select(keys);
    }

    @Bean
    JwtDecoder jwtDecoder(JWKSource<SecurityContext> keys) {
        return OAuth2AuthorizationServerConfiguration.jwtDecoder(keys);
    }

    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> claims() {
        return context -> {
            if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
                var login = (StaffSession) context.getPrincipal().getPrincipal();
                context.getJwsHeader().type("at+jwt");
                context.getClaims().audience(List.of(realm.audience()))
                        .claim("client_id", realm.client()).claim("session_version", login.version());
            }
        };
    }

    @Bean
    @Order(1)
    SecurityFilterChain protocol(HttpSecurity http, StaffGrants grants, StaffDirectory directory,
                                 @Value("${fluxcore.introspection-hash}") String hash,
                                 @Value("${fluxcore.auth.machine-secret.early-review-enabled:false}") boolean earlyReview) throws Exception {
        var machine = new MachineSecretEncoder("{bcrypt}" + hash,
                PasswordEncoderFactories.createDelegatingPasswordEncoder(), System::nanoTime, earlyReview, realm.site());
        var server = OAuth2AuthorizationServerConfigurer.authorizationServer();
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(realm.origin()));
        cors.setAllowedMethods(List.of("GET", "POST"));
        cors.setAllowedHeaders(List.of("Content-Type", "Accept"));
        var routes = new UrlBasedCorsConfigurationSource();
        for (String path : List.of("/.well-known/openid-configuration", "/oauth2/token", "/oauth2/jwks")) {
            routes.registerCorsConfiguration(path, cors);
        }
        var cache = new HttpSessionRequestCache();
        cache.setRequestMatcher(r -> "/oauth2/authorize".equals(r.getServletPath()));
        return http.securityMatcher("/oauth2/authorize", "/oauth2/token", "/oauth2/introspect",
                        "/oauth2/jwks", "/.well-known/openid-configuration")
                .with(server, config -> config.clientAuthentication(client -> client.authenticationProviders(providers ->
                        providers.stream().filter(ClientSecretAuthenticationProvider.class::isInstance)
                                .map(ClientSecretAuthenticationProvider.class::cast)
                                .forEach(provider -> provider.setPasswordEncoder(machine))))
                        .oidc(oidc -> oidc.providerConfigurationEndpoint(endpoint ->
                        endpoint.providerConfigurationCustomizer(metadata -> metadata.claims(values -> {
                            values.keySet().removeIf(key -> key.startsWith("revocation_endpoint")
                                    || key.startsWith("device_authorization_endpoint")
                                    || key.equals("userinfo_endpoint") || key.startsWith("pushed_authorization"));
                            values.put("grant_types_supported", List.of("authorization_code"));
                            values.put("token_endpoint_auth_methods_supported", List.of("none"));
                            values.put("introspection_endpoint_auth_methods_supported", List.of("client_secret_basic"));
                            values.put("scopes_supported", List.of("openid", realm.scope()));
                            values.put("code_challenge_methods_supported", List.of("S256"));
                        })))))
                .cors(config -> config.configurationSource(routes))
                .requestCache(config -> config.requestCache(cache))
                .addFilterAfter(new ProtocolGuard(grants, directory, realm), CorsFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")))
                .build();
    }

    // 弹窗退出仅接受显式 Bearer，禁止使用浏览器会话。原有表单仍要求 CSRF。
    @Bean
    @Order(2)
    SecurityFilterChain sessionLogout(HttpSecurity http) throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(realm.origin()));
        cors.setAllowedMethods(List.of("POST"));
        cors.setAllowedHeaders(List.of("Authorization"));
        var routes = new UrlBasedCorsConfigurationSource();
        routes.registerCorsConfiguration(SESSION_LOGOUT, cors);
        return http.securityMatcher(SESSION_LOGOUT)
                .cors(config -> config.configurationSource(routes))
                .sessionManagement(config -> config.sessionCreationPolicy(
                        org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.ignoringRequestMatchers(SESSION_LOGOUT))
                .authorizeHttpRequests(auth -> auth.requestMatchers(org.springframework.http.HttpMethod.POST, SESSION_LOGOUT)
                        .permitAll().anyRequest().denyAll())
                .build();
    }

    @Bean
    SecurityFilterChain login(HttpSecurity http, StaffLogin provider) throws Exception {
        var saved = new SavedRequestAwareAuthenticationSuccessHandler();
        saved.setDefaultTargetUrl(realm.origin() + "/");
        return http.authenticationManager(new ProviderManager(provider))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/login", realm == Realm.MALL ? "/register" : "/actuator/health").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/session/session.css",
                                "/session/session.js", "/session/core.svg", "/session/mall.svg").permitAll()
                        .requestMatchers("/connect/logout").authenticated().anyRequest().denyAll())
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .headers(headers -> headers.contentSecurityPolicy(csp ->
                        csp.policyDirectives("default-src 'none'; style-src 'self'; img-src 'self'; "
                                + "script-src 'self'; base-uri 'none'; form-action 'self' " + realm.origin() + "; frame-ancestors 'none'")))
                .exceptionHandling(config -> config.authenticationEntryPoint((r, s, e) -> {
                    if ("/connect/logout".equals(r.getServletPath())) {
                        failure(realm, s, 401, "登录已过期", "请返回运营后台重新登录。");
                    } else {
                        s.setStatus(401);
                    }
                }).accessDeniedHandler((r, s, e) -> failure(realm, s, 403, "请求已失效", "请返回运营后台重试。")))
                .formLogin(form -> form.loginPage("/login")
                        .successHandler((request, response, authentication) -> {
                            request.getSession().setAttribute("staffLogin", authentication.getPrincipal());
                            saved.onAuthenticationSuccess(request, response, authentication);
                        })
                        .failureHandler((request, response, failure) -> {
                            if (failure instanceof LockedException) {
                                response.setHeader("Retry-After", "600");
                                SessionPages.failure(realm, response, 429, "登录尝试过于频繁", "请等待 600 秒后从后台重新登录。");
                            } else if (failure instanceof AuthenticationServiceException) {
                                SessionPages.failure(realm, response, 503, "认证服务暂不可用", "请稍后从后台重新登录。");
                            } else {
                                response.sendRedirect(realm.prefix() + "/login?error");
                            }
                        }))
                .build();
    }
}
