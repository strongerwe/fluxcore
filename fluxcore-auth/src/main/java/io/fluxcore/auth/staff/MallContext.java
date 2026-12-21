package io.fluxcore.auth.staff;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.fluxcore.mvc.MvcTraceFilter;
import jakarta.servlet.*;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.http.Rfc6265CookieProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.filter.DelegatingFilterProxy;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.file.*;
import java.util.*;

/**
 * 在同一 Auth 端口挂载独立商城 Servlet 应用，隔离会话、过滤链、授权存储和签名密钥。
 *
 * <p>类型：class；源文件：MallContext.java</p>
 * <p>创建时间：2026-12-18 15:29:25</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-18
 */
@Component
@Profile("staff-local & mall-local")
final class MallContext {
    private final Path settings;

    MallContext(@Value("${FLUXCORE_AUTH_SETTINGS}") String settings) {
        this.settings = Path.of(settings).toAbsolutePath();
    }

    @EventListener
    void mount(ServletWebServerInitializedEvent event) throws Exception {
        var host = ((TomcatWebServer) event.getWebServer()).getTomcat().getHost();
        var context = new StandardContext();
        context.setName("/mall");
        context.setPath("/mall");
        context.setParentClassLoader(getClass().getClassLoader());
        context.setSessionCookieName("FCMALL_LOCAL");
        context.setSessionCookiePath("/mall");
        context.setUseHttpOnly(true);
        var processor = new Rfc6265CookieProcessor();
        processor.setSameSiteCookies("lax");
        context.setCookieProcessor(processor);
        context.addLifecycleListener(new Tomcat.FixContextListener());
        var config = new Properties();
        try (var in = Files.newInputStream(settings.resolveSibling("mall/user.properties"))) {
            config.load(in);
        }
        String hash = Objects.requireNonNull(config.getProperty("fluxcore.mall.hash"));
        context.addServletContainerInitializer((classes, servlet) -> configure(servlet, hash), Set.of());
        host.addChild(context);
        if (!context.getState().isAvailable()) {
            throw new IllegalStateException("商城认证上下文启动失败");
        }
    }

    private void configure(ServletContext servlet, String hash) {
        servlet.setSessionTrackingModes(Set.of(SessionTrackingMode.COOKIE));
        servlet.setSessionTimeout(30);
        servlet.setRequestCharacterEncoding("UTF-8");
        servlet.setResponseCharacterEncoding("UTF-8");
        var app = new GenericWebApplicationContext(servlet);
        app.getEnvironment().setActiveProfiles("staff-local", "mall-context");
        app.getEnvironment().getPropertySources().addFirst(new MapPropertySource("mall", Map.of(
                "FLUXCORE_AUTH_SETTINGS", settings.toString(), "fluxcore.introspection-hash", hash)));
        app.getBeanFactory().registerSingleton("mallRealm", Realm.MALL);
        app.getBeanFactory().registerSingleton("json", new ObjectMapper());
        new AnnotatedBeanDefinitionReader(app).register(Web.class, AuthSecurity.class, StaffLogin.class,
                StaffDirectory.class, StaffGrants.class, SessionPages.class, Registration.class);
        app.refresh();
        servlet.addListener(new ServletContextListener() {
            @Override public void contextDestroyed(ServletContextEvent event) { app.close(); }
        });
        servlet.addFilter("trace", new MvcTraceFilter())
                .addMappingForUrlPatterns(EnumSet.of(DispatcherType.REQUEST), false, "/*");
        servlet.addFilter("security", new DelegatingFilterProxy("springSecurityFilterChain", app))
                .addMappingForUrlPatterns(EnumSet.of(DispatcherType.REQUEST), true, "/*");
        var dispatcher = servlet.addServlet("mall", new DispatcherServlet(app));
        dispatcher.addMapping("/");
        dispatcher.setLoadOnStartup(1);
    }

    @Profile("mall-context")
    @EnableWebMvc
    @EnableWebSecurity
    static class Web {}
}
