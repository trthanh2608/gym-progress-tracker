package com.gymtracker.config;

import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.TrustedProxyProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PrivateProdConfigTest {

    private static final String SYNTH_DB_PASS = "Syn7h-Db_Cred3ntial!2026";
    private static final String SYNTH_PROXY_KEY = "Syn7h-Proxy_Boundary_Key_32Chars_2026";

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PrivateProdConfig.class);

    @Test
    void privateProdIsOptIn() {
        context.run(app -> assertThat(app).doesNotHaveBean(PrivateProdConfig.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "GYM_PROD_DB_HOST=",
            "GYM_PROD_DB_PORT=",
            "GYM_PROD_DB_SCHEMA=",
            "GYM_PROD_DB_USER=",
            "GYM_PROD_DB_USER=root",
            "GYM_PROD_DB_USER=ROOT",
            "GYM_PROD_DB_PASSWORD=",
            "GYM_PROD_DB_PASSWORD=too-short-pass",
            "GYM_PROD_DB_PASSWORD=Change-Me-Value-123456",
            "GYM_PROD_DB_PASSWORD=Syn7h-Password-Value-99",
            "GYM_PROD_DB_SSL_MODE=DISABLED",
            "GYM_PROD_DB_SSL_MODE=PREFERRED",
            "GYM_PROD_DB_SSL_MODE=REQUIRED",
            "GYM_PROXY_TRUSTED_PROXIES=",
            "GYM_PROXY_TRUSTED_PROXIES=0.0.0.0/0",
            "GYM_PROXY_TRUSTED_PROXIES=10.0.0.5/24",
            "GYM_PROXY_ALLOWED_HOSTS=",
            "GYM_PROXY_ALLOWED_HOSTS=*.internal.test",
            "GYM_PROXY_SHARED_SECRET=",
            "GYM_PROXY_SHARED_SECRET=short-secret-under-32",
            "GYM_PROXY_SHARED_SECRET=placeholder-proxy-boundary-key-12345678"
    })
    void missingOrUnsafeSecretsAndTargetsFailClosedBeforeConnecting(String override) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(override)
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNotNull();
                    assertThat(connected.get()).isFalse();
                    String failureText = String.valueOf(app.getStartupFailure());
                    assertThat(failureText).doesNotContain(SYNTH_DB_PASS);
                    assertThat(failureText).doesNotContain(SYNTH_PROXY_KEY);
                    assertThat(failureText).doesNotContain("Change-Me-Value-123456");
                    assertThat(failureText).doesNotContain("placeholder-proxy-boundary-key-12345678");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/gym_tracker",
            "spring.datasource.username=gym_user",
            "spring.datasource.password=Another-Token-123456",
            "spring.datasource.jndi-name=java:comp/env/jdbc/GymTracker",
            "spring.jpa.hibernate.ddl-auto=update",
            "spring.jpa.generate-ddl=true",
            "spring.jpa.show-sql=true",
            "spring.jpa.defer-datasource-initialization=true",
            "spring.sql.init.mode=always",
            "spring.flyway.enabled=true",
            "spring.flyway.baseline-on-migrate=true",
            "spring.flyway.clean-disabled=false",
            "server.address=0.0.0.0",
            "server.address=::",
            "server.address=198.51.100.10",
            "server.port=80",
            "server.forward-headers-strategy=framework",
            "server.servlet.session.tracking-modes=url",
            "server.servlet.session.cookie.name=CUSTOMID",
            "server.servlet.session.cookie.path=/api",
            "server.servlet.session.cookie.http-only=false",
            "server.servlet.session.cookie.secure=false",
            "server.servlet.session.cookie.same-site=none",
            "server.servlet.session.timeout=10s",
            "server.servlet.session.timeout=24h",
            "gym.security.rate-limit.enabled=false",
            "gym.security.cors.allowed-origins=http://localhost:5173",
            "gym.security.proxy.mode=direct",
            "gym.security.proxy.require-trusted-proxy=false",
            "gym.security.proxy.trusted-proto=http",
            "logging.level.org.hibernate.SQL=DEBUG",
            "logging.level.org.hibernate.orm.jdbc.bind=TRACE",
            "GYM_LOG_DIR=../outside"
    })
    void unsafeProfileOverridesFailClosedBeforeConnecting(String override) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(override)
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNotNull();
                    assertThat(connected.get()).isFalse();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"demo,private-prod", "cutover,private-prod"})
    void rejectsCombiningPrivateProdWithDemoOrCutover(String profiles) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues("spring.profiles.active=" + profiles)
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNotNull();
                    assertThat(connected.get()).isFalse();
                });
    }

    @Test
    void validPrivateProdBuildsVerifiedJdbcUrlAndWiresSecurityCleanly() {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        AtomicReference<PrivateProdConfig.ValidatedDatabaseSettings> captured = new AtomicReference<>();

        new WebApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(
                        WebMvcAutoConfiguration.class,
                        SecurityAutoConfiguration.class))
                .withUserConfiguration(
                        PrivateProdConfig.class,
                        SecurityConfig.class)
                .withBean(LoginAuthenticationProvider.class, () -> mock(LoginAuthenticationProvider.class))
                .withBean(PrivateProdConfig.DataSourceConnector.class, () -> settings -> {
                    connected.set(true);
                    captured.set(settings);
                    return mock(HikariDataSource.class);
                })
                .withPropertyValues(
                        "spring.profiles.active=private-prod",
                        "GYM_SERVER_ADDRESS=127.0.0.1",
                        "GYM_SERVER_PORT=8443",
                        "GYM_PROD_DB_HOST=db.internal.test",
                        "GYM_PROD_DB_PORT=3306",
                        "GYM_PROD_DB_SCHEMA=gym_private_synth",
                        "GYM_PROD_DB_USER=gym_synth_app",
                        "GYM_PROD_DB_PASSWORD=" + SYNTH_DB_PASS,
                        "GYM_PROXY_TRUSTED_PROXIES=127.0.0.1,10.20.0.0/24",
                        "GYM_PROXY_ALLOWED_HOSTS=tracker.internal.test",
                        "GYM_PROXY_SHARED_SECRET=" + SYNTH_PROXY_KEY)
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNull();
                    assertThat(connected.get()).isTrue();
                    PrivateProdConfig.ValidatedDatabaseSettings settings = captured.get();
                    assertThat(settings).isNotNull();
                    assertThat(settings.jdbcUrl()).isEqualTo(
                            "jdbc:mysql://db.internal.test:3306/gym_private_synth"
                                    + "?sslMode=VERIFY_IDENTITY&connectionTimeZone=UTC"
                                    + "&allowLoadLocalInfile=false&allowPublicKeyRetrieval=false&connectTimeout=3000");
                    var proxyConfig = app.getBean(TrustedProxyProperties.ValidatedConfig.class);
                    assertThat(proxyConfig.mode()).isEqualTo(TrustedProxyProperties.Mode.TRUSTED_PROXY);
                    assertThat(proxyConfig.isTrustedProxy("10.20.0.15")).isTrue();
                    assertThat(proxyConfig.requireTrustedProxy()).isTrue();
                    var cors = app.getBean(UrlBasedCorsConfigurationSource.class);
                    assertThat(cors.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/auth/csrf"))
                            .getAllowedOrigins()).isEmpty();
                });
    }

    @Test
    void rejectsAlternateHibernateSchemaGenerationSettings() {
        var customizer = new PrivateProdConfig().privateProdSchemaValidation();
        customizer.customize(Map.of("hibernate.hbm2ddl.auto", "validate"));
        assertThatThrownBy(() -> customizer.customize(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "jakarta.persistence.schema-generation.database.action", "create")))
                .hasMessage("private-prod requires Hibernate validation only.");
    }

    private ApplicationContextRunner validPrivateProd(
            AtomicReference<Boolean> connected,
            AtomicReference<PrivateProdConfig.ValidatedDatabaseSettings> captured) {
        return context
                .withBean(PrivateProdConfig.DataSourceConnector.class, () -> settings -> {
                    connected.set(true);
                    captured.set(settings);
                    return mock(HikariDataSource.class);
                })
                .withPropertyValues(
                        "spring.profiles.active=private-prod",
                        "GYM_PROD_DB_HOST=db.internal.test",
                        "GYM_PROD_DB_PORT=3306",
                        "GYM_PROD_DB_SCHEMA=gym_private_synth",
                        "GYM_PROD_DB_USER=gym_synth_app",
                        "GYM_PROD_DB_PASSWORD=" + SYNTH_DB_PASS,
                        "GYM_PROXY_TRUSTED_PROXIES=127.0.0.1,10.20.0.0/24",
                        "GYM_PROXY_ALLOWED_HOSTS=tracker.internal.test",
                        "GYM_PROXY_SHARED_SECRET=" + SYNTH_PROXY_KEY);
    }
}
