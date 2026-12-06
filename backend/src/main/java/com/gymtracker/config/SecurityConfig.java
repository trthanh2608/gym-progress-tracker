package com.gymtracker.config;

import com.gymtracker.security.AuthRateLimitFilter;
import com.gymtracker.security.AuthRateLimitProperties;
import com.gymtracker.security.AuthRateLimiter;
import com.gymtracker.security.CorsProperties;
import com.gymtracker.security.InMemoryAuthRateLimiter;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SecurityAuditLogger;
import com.gymtracker.security.TrustedProxyFilter;
import com.gymtracker.security.TrustedProxyProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.cloud.CloudPlatform;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.request.async.WebAsyncManagerIntegrationFilter;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.time.Clock;
import java.util.List;

@Configuration
@Import(CorsConfig.class)
@EnableConfigurationProperties({AuthRateLimitProperties.class, TrustedProxyProperties.class, CorsProperties.class})
public class SecurityConfig {

    public static final String API_CONTENT_SECURITY_POLICY =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
    public static final String PERMISSIONS_POLICY =
            "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

    @Bean
    public SecurityAuditLogger securityAuditLogger(ObjectProvider<Clock> clockProvider) {
        return new SecurityAuditLogger(clockProvider.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public AuthRateLimiter authRateLimiter(AuthRateLimitProperties properties, ObjectProvider<Clock> clockProvider) {
        return new InMemoryAuthRateLimiter(properties, clockProvider.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public TrustedProxyProperties.ValidatedConfig trustedProxyConfig(
            TrustedProxyProperties properties, Environment environment) {
        Binder binder = Binder.get(environment);
        try {
            BindResult<String> rawForward = binder.bind("server.forward-headers-strategy", String.class);
            if (rawForward.isBound() && rawForward.get().isBlank()) {
                throw new IllegalStateException(
                        "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust.");
            }
            ServerProperties.ForwardHeadersStrategy forwardStrategy = binder
                    .bind("server.forward-headers-strategy", ServerProperties.ForwardHeadersStrategy.class)
                    .orElse(null);
            if (forwardStrategy != null && forwardStrategy != ServerProperties.ForwardHeadersStrategy.NONE) {
                throw new IllegalStateException(
                        "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust.");
            }
            CloudPlatform platform = CloudPlatform.getActive(environment);
            if (forwardStrategy == null && platform != null && platform.isUsingForwardHeaders()) {
                throw new IllegalStateException(
                        "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust.");
            }
        } catch (BindException ex) {
            throw new IllegalStateException(
                    "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust.");
        }
        try {
            boolean hasRemoteIp = binder.bind("server.tomcat.remoteip", Bindable.mapOf(String.class, Object.class))
                    .map(map -> !map.isEmpty())
                    .orElse(false);
            if (hasRemoteIp) {
                throw new IllegalStateException(
                        "server.tomcat.remoteip.* must not be configured; use gym.security.proxy.* for verified proxy trust.");
            }
        } catch (BindException ex) {
            throw new IllegalStateException(
                    "server.tomcat.remoteip.* must not be configured; use gym.security.proxy.* for verified proxy trust.");
        }
        return properties.validateAndResolve();
    }

    @Bean
    public AuthenticationManager authenticationManager(LoginAuthenticationProvider provider) {
        return new ProviderManager(provider);
    }

    @Bean
    public HttpSessionSecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public HttpSessionCsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    public SessionAuthenticationStrategy sessionAuthenticationStrategy(HttpSessionCsrfTokenRepository repository) {
        // A controller-based login must explicitly rotate the session ID and clear the old CSRF token.
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(repository)));
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            AuthenticationManager authenticationManager,
            HttpSessionSecurityContextRepository contextRepository,
            HttpSessionCsrfTokenRepository csrfRepository,
            UrlBasedCorsConfigurationSource corsSource,
            AuthRateLimiter authRateLimiter,
            TrustedProxyProperties.ValidatedConfig trustedProxyConfig,
            SecurityAuditLogger auditLogger) throws Exception {
        http.authenticationManager(authenticationManager)
                .addFilterBefore(new TrustedProxyFilter(trustedProxyConfig, auditLogger),
                        WebAsyncManagerIntegrationFilter.class)
                .addFilterAfter(new AuthRateLimitFilter(authRateLimiter, auditLogger), CsrfFilter.class)
                .cors(cors -> cors.configurationSource(corsSource))
                .csrf(csrf -> csrf.csrfTokenRepository(csrfRepository))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(API_CONTENT_SECURITY_POLICY))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", PERMISSIONS_POLICY))
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000)))
                .securityContext(context -> context.securityContextRepository(contextRepository)
                        .requireExplicitSave(true))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/api/health/live", "/api/health/ready").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/logout").permitAll()
                        // No user-directory or shared-catalog administration role exists yet.
                        .requestMatchers("/api/users", "/api/users/**").denyAll()
                        // Keep progress private before allowing single-entry catalog reads.
                        .requestMatchers(HttpMethod.GET, "/api/exercises/{id}/progress").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/exercises", "/api/exercises/{id}").permitAll()
                        .requestMatchers("/api/exercises/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                        .requestMatchers("/api/workout-logs", "/api/workout-logs/**",
                                "/api/exercise-sets", "/api/exercise-sets/**",
                                "/api/nutrition-logs", "/api/nutrition-logs/**",
                                "/api/body-weight-logs", "/api/body-weight-logs/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()) {
                                auditLogger.sessionExpired(request);
                            }
                            writeError(response, 401, "Authentication required");
                        })
                        .accessDeniedHandler((request, response, exception) -> {
                            if (exception instanceof CsrfException) {
                                auditLogger.csrfRejected(request);
                            } else {
                                auditLogger.accessDenied(request);
                            }
                            writeError(response, 403, "Access denied or invalid CSRF token");
                        }))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) -> {
                            auditLogger.logoutSuccess(request);
                            response.setStatus(204);
                        }));
        return http.build();
    }

    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message
                + "\",\"error\":\"" + message + "\"}");
    }
}
