package com.gymtracker.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SecurityAuditLogger;
import com.gymtracker.security.TrustedProxyProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.pool.HikariPool;
import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.autoconfigure.web.embedded.TomcatWebServerFactoryCustomizer;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ResourceLock("GLOBAL_LOGBACK_CONTEXT")
class PrivateProdConfigTest {

    private static final String SYNTH_DB_PASS = "Syn7h-Db_Cred3ntial!2026";
    private static final String SYNTH_PROXY_KEY = "Syn7h-Proxy_Boundary_Key_32Chars_2026";

    @TempDir
    Path tempLogDir;

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PrivateProdConfig.class);

    @Test
    void privateProdIsOptIn() {
        context.run(app -> assertThat(app).doesNotHaveBean(PrivateProdConfig.class));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            GYM_PROD_DB_HOST=                                          | Missing or invalid GYM_PROD_DB_HOST.
            GYM_PROD_DB_PORT=                                          | Missing or invalid GYM_PROD_DB_PORT.
            GYM_PROD_DB_PORT=0                                         | Missing or invalid GYM_PROD_DB_PORT.
            GYM_PROD_DB_PORT=70000                                     | Missing or invalid GYM_PROD_DB_PORT.
            GYM_PROD_DB_SCHEMA=                                        | Missing or invalid GYM_PROD_DB_SCHEMA.
            GYM_PROD_DB_SCHEMA=bad-schema!                             | Missing or invalid GYM_PROD_DB_SCHEMA.
            GYM_PROD_DB_USER=                                          | Missing or invalid GYM_PROD_DB_USER.
            GYM_PROD_DB_USER=root                                      | Missing or invalid GYM_PROD_DB_USER.
            GYM_PROD_DB_USER=ROOT                                      | Missing or invalid GYM_PROD_DB_USER.
            GYM_PROD_DB_PASSWORD=                                      | Missing or weak GYM_PROD_DB_PASSWORD.
            GYM_PROD_DB_PASSWORD=too-short-pass                        | Missing or weak GYM_PROD_DB_PASSWORD.
            GYM_PROD_DB_PASSWORD=Change-Me-Value-123456                | Missing or weak GYM_PROD_DB_PASSWORD.
            GYM_PROD_DB_PASSWORD=Syn7h-Password-Value-99               | Missing or weak GYM_PROD_DB_PASSWORD.
            GYM_PROD_DB_SSL_MODE=DISABLED                              | Invalid GYM_PROD_DB_SSL_MODE; must be VERIFY_IDENTITY or VERIFY_CA.
            GYM_PROD_DB_SSL_MODE=PREFERRED                             | Invalid GYM_PROD_DB_SSL_MODE; must be VERIFY_IDENTITY or VERIFY_CA.
            GYM_PROD_DB_SSL_MODE=REQUIRED                              | Invalid GYM_PROD_DB_SSL_MODE; must be VERIFY_IDENTITY or VERIFY_CA.
            GYM_PROXY_TRUSTED_PROXIES=                                 | Trusted proxy mode requires at least one explicit IP or CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_TRUSTED_PROXIES=0.0.0.0/0                        | Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_TRUSTED_PROXIES=128.0.0.0/1                      | Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_TRUSTED_PROXIES=2000::/3                         | Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_TRUSTED_PROXIES=10.0.0.0/8                       | Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_TRUSTED_PROXIES=10.0.0.5/24                      | Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.
            GYM_PROXY_ALLOWED_HOSTS=                                   | Trusted proxy mode requires at least one explicit host in gym.security.proxy.allowed-hosts.
            GYM_PROXY_ALLOWED_HOSTS=*.internal.test                    | Invalid or wildcard host in gym.security.proxy.allowed-hosts.
            GYM_PROXY_SHARED_SECRET=                                   | Missing or weak GYM_PROXY_SHARED_SECRET / gym.security.proxy.shared-secret in private-prod.
            GYM_PROXY_SHARED_SECRET=short-secret-under-32              | Missing or weak GYM_PROXY_SHARED_SECRET / gym.security.proxy.shared-secret in private-prod.
            GYM_PROXY_SHARED_SECRET=placeholder-proxy-boundary-key-12345678 | Missing or weak GYM_PROXY_SHARED_SECRET / gym.security.proxy.shared-secret in private-prod.
            GYM_LOG_DIR=                                               | Missing or blank GYM_LOG_DIR / gym.logging.dir in private-prod.
            GYM_LOG_DIR=relative-logs                                  | GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.
            """)
    void missingOrUnsafeSecretsAndTargetsFailClosedWithExactReasonAndNoLeak(
            String override, String expectedMessage) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(override)
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure()).hasRootCauseMessage(expectedMessage);
                    String failureText = String.valueOf(app.getStartupFailure());
                    assertThat(failureText).doesNotContain(SYNTH_DB_PASS);
                    assertThat(failureText).doesNotContain(SYNTH_PROXY_KEY);
                    assertThat(failureText).doesNotContain("Change-Me-Value-123456");
                    assertThat(failureText).doesNotContain("placeholder-proxy-boundary-key-12345678");
                });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            spring.datasource.url=jdbc:mysql://127.0.0.1:3306/gym_tracker | Unsafe private-prod datasource override.
            spring.datasource.username=gym_user                             | Unsafe private-prod datasource override.
            spring.datasource.password=Another-Token-123456                 | Unsafe private-prod datasource override.
            spring.datasource.jndi-name=java:comp/env/jdbc/GymTracker       | Unsafe private-prod datasource override.
            spring.datasource.jndiName=java:comp/env/jdbc/GymTracker        | Unsafe private-prod datasource override.
            spring.jpa.hibernate.ddl-auto=update                            | Unsafe private-prod schema or initialization configuration.
            spring.jpa.hibernate.ddlAuto=update                             | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.hbm2ddl.auto=create             | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.show_sql=true                   | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.show-sql=true                   | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.hbm2ddl.import_files=evil.sql   | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.sql-load-script-source=evil.sql | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.javax.persistence.sql-load-script-source=evil.sql   | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.log_slow_query=1                        | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.log-slow-query=1                        | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.schema_management_tool=custom           | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.hibernate.schema-management-tool=custom           | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.create-database-schemas=true  | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.javax.persistence.create-database-schemas=true    | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.schema-generation-connection=ds | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.javax.persistence.schema-generation-connection=ds   | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.jtaDataSource=ds              | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.jta-data-source=ds            | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.jakarta.persistence.nonJtaDataSource=ds           | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.javax.persistence.jtaDataSource=ds                | Unsafe private-prod schema or initialization configuration.
            spring.jpa.properties.javax.persistence.nonJtaDataSource=ds             | Unsafe private-prod schema or initialization configuration.
            spring.jpa.generate-ddl=true                                    | Unsafe private-prod schema or initialization configuration.
            spring.jpa.generateDdl=true                                     | Unsafe private-prod schema or initialization configuration.
            spring.jpa.show-sql=true                                        | Unsafe private-prod schema or initialization configuration.
            spring.jpa.showSql=true                                         | Unsafe private-prod schema or initialization configuration.
            spring.jpa.open-in-view=true                                    | Unsafe private-prod schema or initialization configuration.
            spring.jpa.openInView=true                                      | Unsafe private-prod schema or initialization configuration.
            spring.jpa.defer-datasource-initialization=true                 | Unsafe private-prod schema or initialization configuration.
            spring.jpa.deferDatasourceInitialization=true                   | Unsafe private-prod schema or initialization configuration.
            spring.sql.init.mode=always                                     | Unsafe private-prod schema or initialization configuration.
            spring.flyway.enabled=true                                      | Unsafe private-prod schema or initialization configuration.
            spring.flyway.baseline-on-migrate=true                          | Unsafe private-prod schema or initialization configuration.
            spring.flyway.baselineOnMigrate=true                            | Unsafe private-prod schema or initialization configuration.
            spring.flyway.clean-disabled=false                              | Unsafe private-prod schema or initialization configuration.
            spring.flyway.cleanDisabled=false                               | Unsafe private-prod schema or initialization configuration.
            server.address=0.0.0.0                                          | private-prod server.address must be loopback or RFC1918/RFC4193 private IP.
            server.address=::                                               | private-prod server.address must be loopback or RFC1918/RFC4193 private IP.
            server.address=198.51.100.10                                    | private-prod server.address must be loopback or RFC1918/RFC4193 private IP.
            server.address=public.example.test                              | private-prod server.address must be loopback or RFC1918/RFC4193 private IP.
            server.port=80                                                  | Invalid private-prod server.port.
            server.forward-headers-strategy=                                | private-prod requires server.forward-headers-strategy=none.
            server.forward-headers-strategy=framework                       | private-prod requires server.forward-headers-strategy=none.
            server.forwardHeadersStrategy=framework                         | private-prod requires server.forward-headers-strategy=none.
            server.forward-headers-strategy=native                          | private-prod requires server.forward-headers-strategy=none.
            server.forwardHeadersStrategy=native                            | private-prod requires server.forward-headers-strategy=none.
            server.tomcat.remoteip.remote-ip-header=X-Forwarded-For         | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.tomcat.remoteip.remoteIpHeader=X-Forwarded-For           | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.tomcat.remoteip.protocol-header=X-Forwarded-Proto        | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.tomcat.remoteip.protocolHeader=X-Forwarded-Proto         | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.tomcat.remoteip.trusted-proxies=10\\.20\\.0\\..*         | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.tomcat.remoteip.internal-proxies=10\\.0\\.0\\.1          | private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.
            server.error.include-stacktrace=always                          | private-prod must never expose error details or stack traces.
            server.error.includeStacktrace=always                           | private-prod must never expose error details or stack traces.
            server.error.includeException=true                              | private-prod must never expose error details or stack traces.
            server.servlet.session.tracking-modes=url                       | private-prod requires cookie-only session tracking.
            server.servlet.session.trackingModes=url                        | private-prod requires cookie-only session tracking.
            server.servlet.session.tracking-modes[0]=url                    | private-prod requires cookie-only session tracking.
            server.servlet.session.cookie.name=CUSTOMID                     | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.path=/api                         | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.http-only=false                   | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.httpOnly=false                    | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.secure=false                      | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.same-site=none                    | Unsafe private-prod session cookie configuration.
            server.servlet.session.cookie.sameSite=none                     | Unsafe private-prod session cookie configuration.
            server.servlet.session.timeout=10s                              | private-prod session timeout must be between 5m and 120m.
            server.servlet.session.timeout=24h                              | private-prod session timeout must be between 5m and 120m.
            gym.security.rate-limit.enabled=false                           | private-prod requires gym.security.rate-limit.enabled=true.
            gym.security.rateLimit.enabled=false                            | private-prod requires gym.security.rate-limit.enabled=true.
            gym.security.cors.allowed-origins=http://localhost:5173         | private-prod requires empty gym.security.cors.allowed-origins.
            gym.security.cors.allowedOrigins=http://localhost:5173          | private-prod requires empty gym.security.cors.allowed-origins.
            gym.security.cors.allowed-origins[0]=http://localhost:5173      | private-prod requires empty gym.security.cors.allowed-origins.
            gym.security.proxy.mode=direct                                  | private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.
            gym.security.proxy.require-trusted-proxy=false                  | private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.
            gym.security.proxy.requireTrustedProxy=false                    | private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.
            gym.security.proxy.trusted-proto=http                           | private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.
            gym.security.proxy.trustedProto=http                            | private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.
            logging.level.org.hibernate.SQL=DEBUG                           | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.sql=DEBUG                           | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.SQL.child=DEBUG                     | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.orm.jdbc.bind=TRACE                 | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.orm.jdbc.bind.internal=TRACE        | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.sql=DEBUG                                         | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.SQL=ERROR                                         | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.SQL_SLOW=DEBUG                      | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.sql_slow=INFO                       | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate.tool.hbm2ddl=DEBUG                  | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.springframework.jdbc.core=DEBUG               | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.springframework.jdbc.core.JdbcTemplate=TRACE  | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.jooq=DEBUG                                    | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.jooq.tools.LoggerListener=TRACE               | private-prod requires SQL and JDBC bind logging to remain OFF.
            logging.level.org.hibernate=DEBUG                               | private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.
            logging.level.org.hibernate=TRACE                               | private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.
            logging.level.org.hibernate=INFO                                | private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.
            logging.level.ORG.HIBERNATE=DEBUG                               | private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.
            logging.level.org.hibernate.engine=DEBUG                        | private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.
            logging.level.org.springframework.web=DEBUG                     | private-prod requires logging.level.org.springframework.web to be ERROR or OFF.
            logging.level.org.springframework.web=INFO                      | private-prod requires logging.level.org.springframework.web to be ERROR or OFF.
            logging.level.ORG.SPRINGFRAMEWORK.WEB=WARN                      | private-prod requires logging.level.org.springframework.web to be ERROR or OFF.
            logging.level.org.springframework.web.servlet=DEBUG             | private-prod requires logging.level.org.springframework.web to be ERROR or OFF.
            logging.level.web=DEBUG                                         | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.WEB=INFO                                          | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.org.springframework.http=DEBUG                    | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.org.springframework.http.converter=TRACE          | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.org.springframework.core.codec=DEBUG              | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.org.springframework.core.codec.json=TRACE         | private-prod requires web, HTTP, and codec logging to be ERROR or OFF.
            logging.level.com.gymtracker.security.audit=OFF                 | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.com.gymtracker.security.audit=ERROR               | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.com.gymtracker.security.audit=WARN                | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.com.gymtracker.security.audit=TRACE               | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.COM.GYMTRACKER.SECURITY.AUDIT=OFF                 | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.com.gymtracker.security.audit.detail=WARN         | private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.
            logging.level.root=DEBUG                                        | private-prod forbids DEBUG or TRACE on ancestor logger 'root'.
            logging.level.root=TRACE                                        | private-prod forbids DEBUG or TRACE on ancestor logger 'root'.
            logging.level.ROOT=DEBUG                                        | private-prod forbids DEBUG or TRACE on ancestor logger 'root'.
            logging.level.org=DEBUG                                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org'.
            logging.level.org=TRACE                                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org'.
            logging.level.ORG=DEBUG                                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org'.
            logging.level.org.springframework=DEBUG                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.
            logging.level.org.springframework=TRACE                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.
            logging.level.ORG.SPRINGFRAMEWORK=DEBUG                         | private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.
            logging.level.org.springframework.core=DEBUG                    | private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework.core'.
            logging.level.org.springframework.jdbc=DEBUG                    | private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework.jdbc'.
            logging.level.com=DEBUG                                         | private-prod forbids DEBUG or TRACE on ancestor logger 'com'.
            logging.level.com.gymtracker=DEBUG                              | private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.
            logging.level.com.gymtracker=TRACE                              | private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.
            logging.level.COM.GYMTRACKER=DEBUG                              | private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.
            logging.level.com.gymtracker.security=DEBUG                     | private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker.security'.
            logging.group.custom=org.hibernate.SQL                          | private-prod forbids custom logging.group.* definitions.
            logging.group.mygroup[0]=org.hibernate.orm.jdbc.bind            | private-prod forbids custom logging.group.* definitions.
            logging.config=classpath:custom-logback.xml                     | private-prod forbids overriding logging.config.
            debug=true                                                      | private-prod forbids Spring Boot debug or trace logging switches.
            trace=true                                                      | private-prod forbids Spring Boot debug or trace logging switches.
            debug=TRUE                                                      | private-prod forbids Spring Boot debug or trace logging switches.
            debug=FALSE                                                     | private-prod forbids Spring Boot debug or trace logging switches.
            debug=                                                          | private-prod forbids Spring Boot debug or trace logging switches.
            trace=                                                          | private-prod forbids Spring Boot debug or trace logging switches.
            """)
    void unsafeProfileOverridesAndRelaxedBindingVariantsFailClosedOnExactGuard(
            String override, String expectedMessage) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(override)
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure()).hasRootCauseMessage(expectedMessage);
                });
    }

    @Test
    void indexedSessionTrackingListAndEnvVarStyleOverridesCannotBypassGuards() {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);

        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(
                        "server.servlet.session.tracking-modes[0]=cookie",
                        "server.servlet.session.tracking-modes[1]=url")
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod requires cookie-only session tracking.");
                });

        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                                "SERVER_FORWARD_HEADERS_STRATEGY", "framework"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod requires server.forward-headers-strategy=none.");
                });

        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                                "GYM_SECURITY_RATE_LIMIT_ENABLED", "false"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod requires gym.security.rate-limit.enabled=true.");
                });

        // Real SpringApplication lifecycle (WebApplicationType.NONE) with KUBERNETES vars & blank forward-headers-strategy fails closed.
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues("server.forward-headers-strategy=")
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                                "KUBERNETES_SERVICE_HOST", "10.96.0.1",
                                "KUBERNETES_SERVICE_PORT", "443"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod requires server.forward-headers-strategy=none.");
                });

        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                                "SERVER_TOMCAT_REMOTEIP_REMOTE_IP_HEADER", "X-Forwarded-For"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.");
                });
    }

    @Test
    void tomcatCustomizerDoesNotInstallRemoteIpValveEvenOnCloudPlatformAndValidLoggingVariantsSucceed() {
        MockEnvironment cloudEnv = new MockEnvironment();
        cloudEnv.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                        "KUBERNETES_SERVICE_HOST", "10.96.0.1",
                        "KUBERNETES_SERVICE_PORT", "443")));
        cloudEnv.setProperty("server.forward-headers-strategy", "none");
        ServerProperties serverProperties = Binder.get(cloudEnv).bindOrCreate("server", ServerProperties.class);
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory();
        new TomcatWebServerFactoryCustomizer(cloudEnv, serverProperties).customize(factory);
        assertThat(factory.getEngineValves()).noneMatch(RemoteIpValve.class::isInstance);

        // Precedence & case-folding logging checks against effective Spring Boot Binder resolution:
        // 1. Higher-precedence property source with lowercase SQL=DEBUG overrides YAML's org.hibernate.SQL=OFF -> fails closed.
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("cliOverride", Map.of(
                                "logging.level.org.hibernate.sql", "DEBUG"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod requires SQL and JDBC bind logging to remain OFF.");
                });

        // 2. Higher-precedence uppercase audit=OFF overrides YAML's com.gymtracker.security.audit=INFO -> fails closed.
        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("cliAuditConflict", Map.of(
                                "logging.level.COM.GYMTRACKER.SECURITY.AUDIT", "OFF"))))
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage(
                                    "private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.");
                });

        // 3. Lower-precedence conflicting audit=OFF is shadowed by higher-precedence YAML INFO -> effective config is safe.
        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(
                        new MapPropertySource("lowerAuditConflict", Map.of(
                                "logging.level.COM.GYMTRACKER.SECURITY.AUDIT", "OFF"))))
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNull();
                    assertThat(connected.get()).isTrue();
                });
        connected.set(false);

        Map<Map<String, Object>, String> envOverrides = new LinkedHashMap<>();
        envOverrides.put(Map.of("DEBUG", "true"), "private-prod forbids Spring Boot debug or trace logging switches.");
        envOverrides.put(Map.of("TRACE", "true"), "private-prod forbids Spring Boot debug or trace logging switches.");
        envOverrides.put(Map.of("LOGGING_CONFIG", "/tmp/evil-logback.xml"), "private-prod forbids overriding logging.config.");
        envOverrides.put(Map.of("LOGGING_LEVEL_ROOT", "DEBUG"), "private-prod forbids DEBUG or TRACE on ancestor logger 'root'.");
        envOverrides.put(Map.of("LOGGING_LEVEL_ORG", "DEBUG"), "private-prod forbids DEBUG or TRACE on ancestor logger 'org'.");
        envOverrides.put(Map.of("LOGGING_LEVEL_ORG_SPRINGFRAMEWORK", "DEBUG"),
                "private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.");
        envOverrides.put(Map.of("LOGGING_LEVEL_ORG_HIBERNATE", "DEBUG"),
                "private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.");
        envOverrides.put(Map.of("LOGGING_LEVEL_COM_GYMTRACKER", "DEBUG"),
                "private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.");
        envOverrides.put(Map.of("LOGGING_LEVEL_ORG_HIBERNATE_SQL_SLOW", "DEBUG"),
                "private-prod requires SQL and JDBC bind logging to remain OFF.");
        for (Map.Entry<Map<String, Object>, String> entry : envOverrides.entrySet()) {
            validPrivateProd(connected, new AtomicReference<>())
                    .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                            new SystemEnvironmentPropertySource("systemEnvironment", entry.getKey())))
                    .run(app -> {
                        assertThat(connected.get()).isFalse();
                        assertThat(app.getStartupFailure())
                                .hasRootCauseMessage(entry.getValue());
                    });
        }

        // Higher-precedence ancestor override (ORG.HIBERNATE=DEBUG) fails closed; lower-precedence is shadowed by YAML WARN.
        validPrivateProd(connected, new AtomicReference<>())
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addLast(
                        new MapPropertySource("lowerHibernateConflict", Map.of(
                                "logging.level.org.hibernate", "DEBUG"))))
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNull();
                    assertThat(connected.get()).isTrue();
                });
        connected.set(false);

        // System property override for logging.config or debug fails closed too.
        validPrivateProd(connected, new AtomicReference<>())
                .withSystemProperties("logging.config=classpath:evil.xml")
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod forbids overriding logging.config.");
                });

        // Harmless unrelated loggers, explicit safe boundary levels, root=WARN, debug=false, audit=DEBUG, and safe JPA props succeed.
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues(
                        "debug=false",
                        "trace=false",
                        "logging.level.root=WARN",
                        "logging.level.org=INFO",
                        "logging.level.org.springframework=WARN",
                        "logging.level.org.hibernate=WARN",
                        "logging.level.com.gymtracker=INFO",
                        "logging.level.sql=OFF",
                        "logging.level.web=ERROR",
                        "logging.level.org.springframework.web=OFF",
                        "logging.level.org.springframework.http=OFF",
                        "logging.level.org.springframework.core.codec=ERROR",
                        "logging.level.org.springframework.jdbc.core=OFF",
                        "logging.level.org.hibernate.SQL_SLOW=OFF",
                        "logging.level.com.gymtracker.security.audit=DEBUG",
                        "logging.level.com.example.harmless=DEBUG",
                        "logging.level.COM.EXAMPLE.HARMLESS=INFO",
                        "spring.jpa.properties.hibernate.hbm2ddl.auto=validate",
                        "spring.jpa.properties.hibernate.show_sql=false",
                        "spring.jpa.properties.hibernate.jdbc.time_zone=UTC")
                .run(app -> {
                    assertThat(app.getStartupFailure()).isNull();
                    assertThat(connected.get()).isTrue();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"demo,private-prod", "cutover,private-prod"})
    void rejectsCombiningPrivateProdWithDemoOrCutover(String profiles) {
        AtomicReference<Boolean> connected = new AtomicReference<>(false);
        validPrivateProd(connected, new AtomicReference<>())
                .withPropertyValues("spring.profiles.active=" + profiles)
                .run(app -> {
                    assertThat(connected.get()).isFalse();
                    assertThat(app.getStartupFailure())
                            .hasRootCauseMessage("private-prod cannot be combined with demo or cutover profiles.");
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
                        "GYM_LOG_DIR=" + tempLogDir.toAbsolutePath(),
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
                    assertThat(proxyConfig.isTrustedProxy("10.20.1.15")).isFalse();
                    assertThat(proxyConfig.requireTrustedProxy()).isTrue();
                    var cors = app.getBean(UrlBasedCorsConfigurationSource.class);
                    assertThat(cors.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/auth/csrf"))
                            .getAllowedOrigins()).isEmpty();
                });
    }

    @Test
    void openAndVerifyPoolVerifiesSchemaClosesPoolOnFailureAndSanitizesPoolInitializationErrors() throws Exception {
        // 1. Happy path: SELECT 1, DATABASE() matches expected schema and keeps pool open.
        HikariDataSource okPool = mock(HikariDataSource.class);
        Connection okConn = mock(Connection.class);
        Statement okStmt = mock(Statement.class);
        ResultSet okRs = mock(ResultSet.class);
        when(okPool.getConnection()).thenReturn(okConn);
        when(okConn.createStatement()).thenReturn(okStmt);
        when(okStmt.executeQuery("SELECT 1, DATABASE()")).thenReturn(okRs);
        when(okRs.next()).thenReturn(true);
        when(okRs.getInt(1)).thenReturn(1);
        when(okRs.getString(2)).thenReturn("gym_private_synth");

        HikariDataSource verifiedPool = PrivateProdConfig.openAndVerifyPool(() -> okPool, "gym_private_synth");
        assertThat(verifiedPool).isSameAs(okPool);
        verify(okStmt).setQueryTimeout(2);
        verify(okPool, never()).close();

        // 2. Unexpected schema: closes pool and throws sanitized error without leaking either schema name.
        HikariDataSource wrongSchemaPool = mock(HikariDataSource.class);
        Connection wsConn = mock(Connection.class);
        Statement wsStmt = mock(Statement.class);
        ResultSet wsRs = mock(ResultSet.class);
        when(wrongSchemaPool.getConnection()).thenReturn(wsConn);
        when(wsConn.createStatement()).thenReturn(wsStmt);
        when(wsStmt.executeQuery("SELECT 1, DATABASE()")).thenReturn(wsRs);
        when(wsRs.next()).thenReturn(true);
        when(wsRs.getInt(1)).thenReturn(1);
        when(wsRs.getString(2)).thenReturn("wrong_sensitive_schema");

        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> wrongSchemaPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (schema_mismatch).")
                .hasNoCause()
                .hasMessageNotContaining("wrong_sensitive_schema")
                .hasMessageNotContaining("gym_private_synth");
        verify(wrongSchemaPool).close();

        // 3. SQLException: closes pool and exposes sanitized SQLState only (never URL/user/host).
        HikariDataSource sqlErrPool = mock(HikariDataSource.class);
        when(sqlErrPool.getConnection()).thenThrow(new SQLException(
                "Access denied for user 'secret_db_user'@'10.20.0.9' to jdbc:mysql://db.internal.test:3306/gym_private_synth",
                "28000"));
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> sqlErrPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (sql_state=28000).")
                .hasNoCause()
                .hasMessageNotContaining("secret_db_user")
                .hasMessageNotContaining("db.internal.test")
                .hasMessageNotContaining("jdbc:mysql");
        verify(sqlErrPool).close();

        // 4. Hikari PoolInitializationException (RuntimeException): closes pool and never rethrows raw cause/URL.
        HikariDataSource poolInitErrPool = mock(HikariDataSource.class);
        SQLException rawCause = new SQLException(
                "Communications link failure for jdbc:mysql://db.internal.test:3306/gym_private_synth password=" + SYNTH_DB_PASS,
                "08S01");
        when(poolInitErrPool.getConnection()).thenThrow(new HikariPool.PoolInitializationException(rawCause));
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> poolInitErrPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (error_type=PoolInitializationException).")
                .hasNoCause()
                .hasMessageNotContaining(SYNTH_DB_PASS)
                .hasMessageNotContaining("db.internal.test")
                .hasMessageNotContaining("jdbc:mysql");
        verify(poolInitErrPool).close();

        // 5. Pool supplier fails before returning a pool -> throws sanitized error without NPE.
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(
                () -> { throw new RuntimeException("jdbc:mysql://secret-host/secret-db"); },
                "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (error_type=RuntimeException).")
                .hasNoCause()
                .hasMessageNotContaining("secret-host");

        // 6. connection.close() throws SQLException -> pool is closed cleanly and SQLState sanitized.
        HikariDataSource connCloseFailPool = mock(HikariDataSource.class);
        Connection ccConn = mock(Connection.class);
        Statement ccStmt = mock(Statement.class);
        ResultSet ccRs = mock(ResultSet.class);
        when(connCloseFailPool.getConnection()).thenReturn(ccConn);
        when(ccConn.createStatement()).thenReturn(ccStmt);
        when(ccStmt.executeQuery("SELECT 1, DATABASE()")).thenReturn(ccRs);
        when(ccRs.next()).thenReturn(true);
        when(ccRs.getInt(1)).thenReturn(1);
        when(ccRs.getString(2)).thenReturn("gym_private_synth");
        doThrow(new SQLException("close leak jdbc:mysql://db.internal.test", "08003")).when(ccConn).close();
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> connCloseFailPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (sql_state=08003).")
                .hasNoCause()
                .hasMessageNotContaining("db.internal.test");
        verify(connCloseFailPool, times(1)).close();

        // 7. pool.close() throws RuntimeException after SQLException -> original sanitized error preserved.
        HikariDataSource poolCloseFailPool = mock(HikariDataSource.class);
        when(poolCloseFailPool.getConnection()).thenThrow(new SQLException("auth fail", "28000"));
        doThrow(new RuntimeException("pool close secret leak")).when(poolCloseFailPool).close();
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> poolCloseFailPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (sql_state=28000).")
                .hasNoCause()
                .hasMessageNotContaining("pool close secret leak");
        verify(poolCloseFailPool, times(1)).close();

        // 8. Both connection.close() and pool.close() fail -> sanitized connection sql_state preserved.
        HikariDataSource bothCloseFailPool = mock(HikariDataSource.class);
        Connection bcConn = mock(Connection.class);
        Statement bcStmt = mock(Statement.class);
        ResultSet bcRs = mock(ResultSet.class);
        when(bothCloseFailPool.getConnection()).thenReturn(bcConn);
        when(bcConn.createStatement()).thenReturn(bcStmt);
        when(bcStmt.executeQuery("SELECT 1, DATABASE()")).thenReturn(bcRs);
        when(bcRs.next()).thenReturn(true);
        when(bcRs.getInt(1)).thenReturn(1);
        when(bcRs.getString(2)).thenReturn("gym_private_synth");
        doThrow(new SQLException("conn close fail", "08003")).when(bcConn).close();
        doThrow(new RuntimeException("pool close fail")).when(bothCloseFailPool).close();
        assertThatThrownBy(() -> PrivateProdConfig.openAndVerifyPool(() -> bothCloseFailPool, "gym_private_synth"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unable to verify the private-prod database connection (sql_state=08003).")
                .hasNoCause()
                .hasMessageNotContaining("pool close fail");
        verify(bothCloseFailPool, times(1)).close();
    }

    @Test
    void earlyLogDirectoryValidatorAndStartupGuardRejectInvalidAndUncPathsBeforeLogbackCreatesFiles() {
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(null))
                .hasMessage("Missing or blank GYM_LOG_DIR / gym.logging.dir in private-prod.");
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("   "))
                .hasMessage("Missing or blank GYM_LOG_DIR / gym.logging.dir in private-prod.");
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("relative-logs"))
                .hasMessage("GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");
        for (String uncCandidate : java.util.List.of(
                "\\\\server\\share\\logs",
                "//server/share/logs",
                "/\\server\\share\\logs",
                "\\/server/share/logs",
                "///server/share/logs",
                "\\\\\\server\\share\\logs",
                "/\\/server/share/logs",
                "\\\\?\\C:\\logs")) {
            assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(uncCandidate))
                    .hasMessage("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: network/UNC paths are not allowed.");
        }
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                tempLogDir.toAbsolutePath().resolve("nested/../escaped").toString()))
                .hasMessage("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: path traversal or control characters are not allowed.");
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                tempLogDir.toAbsolutePath() + "\nsecret"))
                .hasMessage("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: path traversal or control characters are not allowed.");
        Path rootPath = tempLogDir.toAbsolutePath().getRoot();
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(rootPath.toString()))
                .hasMessage("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod.");
        assertThat(PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                tempLogDir.toAbsolutePath().toString()))
                .isEqualTo(tempLogDir.toAbsolutePath().normalize());

        // Deterministic cross-OS checks via injected pathParser (simulates both Windows and Linux Path semantics).
        Path windowsRootMock = mock(Path.class);
        when(windowsRootMock.toString()).thenReturn("C:\\");
        Path windowsMockPath = mock(Path.class);
        when(windowsMockPath.isAbsolute()).thenReturn(true);
        when(windowsMockPath.getNameCount()).thenReturn(1);
        when(windowsMockPath.getRoot()).thenReturn(windowsRootMock);
        when(windowsMockPath.iterator()).thenReturn(java.util.List.of(Path.of("logs")).iterator());
        when(windowsMockPath.normalize()).thenReturn(windowsMockPath);
        assertThat(PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                "C:\\logs", p -> windowsMockPath))
                .isSameAs(windowsMockPath);

        // Under Linux/Unix Path semantics, a Windows drive path like "C:\logs" is relative and must be rejected.
        Path linuxRelativeWindowsPath = mock(Path.class);
        when(linuxRelativeWindowsPath.isAbsolute()).thenReturn(false);
        when(linuxRelativeWindowsPath.getRoot()).thenReturn(null);
        assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                "C:\\logs", p -> linuxRelativeWindowsPath))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");

        Path posixRootMock = mock(Path.class);
        when(posixRootMock.toString()).thenReturn("/");
        Path posixMockPath = mock(Path.class);
        when(posixMockPath.isAbsolute()).thenReturn(true);
        when(posixMockPath.getNameCount()).thenReturn(3);
        when(posixMockPath.getRoot()).thenReturn(posixRootMock);
        when(posixMockPath.iterator()).thenReturn(java.util.List.of(Path.of("var"), Path.of("log"), Path.of("gym-tracker")).iterator());
        when(posixMockPath.normalize()).thenReturn(posixMockPath);
        assertThat(PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(
                "/var/log/gym-tracker", p -> posixMockPath))
                .isSameAs(posixMockPath);

        // Real host-OS Path::of verification for native absolute vs foreign-OS non-absolute paths.
        if (Path.of("C:\\logs").isAbsolute()) {
            assertThat(PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("C:\\logs"))
                    .isEqualTo(Path.of("C:\\logs"));
            assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("/var/log/gym-tracker"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");
        } else {
            assertThat(PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("/var/log/gym-tracker"))
                    .isEqualTo(Path.of("/var/log/gym-tracker"));
            assertThatThrownBy(() -> PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory("C:\\logs"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");
        }

        // Real SpringApplication lifecycle (WebApplicationType.NONE) rejections BEFORE Logback touches disk:
        SpringApplication missingDirApp = new SpringApplication(PrivateProdConfig.class);
        missingDirApp.setWebApplicationType(WebApplicationType.NONE);
        missingDirApp.setAdditionalProfiles("private-prod");
        assertThatThrownBy(() -> missingDirApp.run("--spring.main.banner-mode=off"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Missing or blank GYM_LOG_DIR / gym.logging.dir in private-prod.");

        Path relativeTarget = Path.of("relative-should-not-exist");
        SpringApplication relativeDirApp = new SpringApplication(PrivateProdConfig.class);
        relativeDirApp.setWebApplicationType(WebApplicationType.NONE);
        relativeDirApp.setAdditionalProfiles("private-prod");
        assertThatThrownBy(() -> relativeDirApp.run(
                "--spring.main.banner-mode=off",
                "--GYM_LOG_DIR=relative-should-not-exist"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");
        assertThat(Files.notExists(relativeTarget)).isTrue();

        Path escapedTarget = tempLogDir.resolve("escaped-target-should-not-exist");
        String traversalInput = tempLogDir.resolve("subdir").toAbsolutePath() + "/../" + escapedTarget.getFileName();
        SpringApplication traversalApp = new SpringApplication(PrivateProdConfig.class);
        traversalApp.setWebApplicationType(WebApplicationType.NONE);
        traversalApp.setAdditionalProfiles("private-prod");
        assertThatThrownBy(() -> traversalApp.run(
                "--spring.main.banner-mode=off",
                "--GYM_LOG_DIR=" + traversalInput))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("path traversal");
        assertThat(Files.notExists(escapedTarget)).isTrue();

        for (String uncCliInput : java.util.List.of(
                "\\\\server\\share\\logs",
                "//server/share/logs",
                "/\\server\\share\\logs",
                "\\/server/share/logs")) {
            SpringApplication uncApp = new SpringApplication(PrivateProdConfig.class);
            uncApp.setWebApplicationType(WebApplicationType.NONE);
            uncApp.setAdditionalProfiles("private-prod");
            assertThatThrownBy(() -> uncApp.run(
                    "--spring.main.banner-mode=off",
                    "--GYM_LOG_DIR=" + uncCliInput))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("network/UNC paths");
        }

        // Real SpringApplication lifecycle with --debug, --trace, or --logging.config fails before Logback initializes.
        for (String flagArg : java.util.List.of("--debug", "--trace")) {
            SpringApplication debugApp = new SpringApplication(PrivateProdConfig.class);
            debugApp.setWebApplicationType(WebApplicationType.NONE);
            debugApp.setAdditionalProfiles("private-prod");
            assertThatThrownBy(() -> debugApp.run(
                    "--spring.main.banner-mode=off",
                    "--GYM_LOG_DIR=" + tempLogDir.toAbsolutePath(),
                    flagArg))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("private-prod forbids Spring Boot debug or trace logging switches.");
        }
        SpringApplication customConfigApp = new SpringApplication(PrivateProdConfig.class);
        customConfigApp.setWebApplicationType(WebApplicationType.NONE);
        customConfigApp.setAdditionalProfiles("private-prod");
        assertThatThrownBy(() -> customConfigApp.run(
                "--spring.main.banner-mode=off",
                "--GYM_LOG_DIR=" + tempLogDir.toAbsolutePath(),
                "--logging.config=classpath:custom-logback.xml"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("private-prod forbids overriding logging.config.");

        // Real SpringApplication lifecycle with valid @TempDir passes early logging stage, keeps audit active, and isolates logs.
        LogbackLoggingSystem loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        try {
            SpringApplication validLogDirApp = new SpringApplication(PrivateProdConfig.class);
            validLogDirApp.setWebApplicationType(WebApplicationType.NONE);
            validLogDirApp.setAdditionalProfiles("private-prod");
            assertThatThrownBy(() -> validLogDirApp.run(
                    "--spring.main.banner-mode=off",
                    "--GYM_LOG_DIR=" + tempLogDir.toAbsolutePath(),
                    "--GYM_PROXY_TRUSTED_PROXIES=127.0.0.1",
                    "--GYM_PROXY_ALLOWED_HOSTS=tracker.internal.test",
                    "--GYM_PROXY_SHARED_SECRET=" + SYNTH_PROXY_KEY))
                    .hasRootCauseMessage("Missing or invalid GYM_PROD_DB_HOST.");
            assertThat(LoggerFactory.getLogger(SecurityAuditLogger.LOGGER_NAME).isInfoEnabled()).isTrue();
            assertThat(Files.exists(tempLogDir.resolve("gym-tracker-app.log"))).isTrue();
            assertThat(Files.exists(tempLogDir.resolve("gym-tracker-security-audit.log"))).isTrue();
        } finally {
            loggingSystem.cleanUp();
            Runnable shutdown = loggingSystem.getShutdownHandler();
            if (shutdown != null) {
                shutdown.run();
            }
            loggingSystem.cleanUp();
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), null, null);
        }
    }

    @Test
    void rejectsAlternateHibernateSchemaGenerationAndShowSqlSettings() {
        var customizer = new PrivateProdConfig().privateProdSchemaValidation();
        customizer.customize(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.show_sql", "false",
                "hibernate.jdbc.time_zone", "UTC"));
        for (Map<String, Object> unsafeEntry : java.util.List.<Map<String, Object>>of(
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.schema-generation.database.action", "create"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.show_sql", "true"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.hbm2ddl.import_files", "evil.sql"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.log_slow_query", "1"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.log-slow-query", "1"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.schema_management_tool", "custom"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.create-database-schemas", "true"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "javax.persistence.create-database-schemas", "true"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.schema-generation-connection", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "javax.persistence.schema-generation-connection", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.jtaDataSource", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.nonJtaDataSource", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "javax.persistence.jtaDataSource", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "javax.persistence.nonJtaDataSource", "ds"))) {
            assertThatThrownBy(() -> customizer.customize(unsafeEntry))
                    .hasMessage("private-prod requires Hibernate validation only.");
        }
    }

    @Test
    void realSpringApplicationEnforcesLoggerHierarchyAndInspectsEffectiveLogbackLevels(@TempDir Path suiteDir)
            throws Exception {
        // 1. Unsafe ancestor levels (DEBUG / TRACE / case variants) fail in EnvironmentPostProcessor BEFORE Logback creates any files.
        Map<String, String> rejectedAncestors = new LinkedHashMap<>();
        rejectedAncestors.put("logging.level.root=DEBUG", "private-prod forbids DEBUG or TRACE on ancestor logger 'root'.");
        rejectedAncestors.put("logging.level.root=TRACE", "private-prod forbids DEBUG or TRACE on ancestor logger 'root'.");
        rejectedAncestors.put("logging.level.org=DEBUG", "private-prod forbids DEBUG or TRACE on ancestor logger 'org'.");
        rejectedAncestors.put("logging.level.org=TRACE", "private-prod forbids DEBUG or TRACE on ancestor logger 'org'.");
        rejectedAncestors.put("logging.level.org.springframework=DEBUG",
                "private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.");
        rejectedAncestors.put("logging.level.ORG.SPRINGFRAMEWORK=TRACE",
                "private-prod forbids DEBUG or TRACE on ancestor logger 'org.springframework'.");
        rejectedAncestors.put("logging.level.org.hibernate=DEBUG",
                "private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.");
        rejectedAncestors.put("logging.level.org.hibernate=TRACE",
                "private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.");
        rejectedAncestors.put("logging.level.com.gymtracker=DEBUG",
                "private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.");
        rejectedAncestors.put("logging.level.com.gymtracker=TRACE",
                "private-prod forbids DEBUG or TRACE on ancestor logger 'com.gymtracker'.");

        int failIdx = 0;
        for (Map.Entry<String, String> entry : rejectedAncestors.entrySet()) {
            Path neverCreatedLogDir = suiteDir.resolve("rejected-" + (++failIdx));
            SpringApplication app = new SpringApplication(PrivateProdConfig.class, MockConnectorConfig.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setAdditionalProfiles("private-prod");
            assertThatThrownBy(() -> app.run(
                    "--spring.main.banner-mode=off",
                    "--GYM_LOG_DIR=" + neverCreatedLogDir.toAbsolutePath(),
                    "--GYM_PROD_DB_HOST=db.internal.test",
                    "--GYM_PROD_DB_PORT=3306",
                    "--GYM_PROD_DB_SCHEMA=gym_private_synth",
                    "--GYM_PROD_DB_USER=gym_synth_app",
                    "--GYM_PROD_DB_PASSWORD=" + SYNTH_DB_PASS,
                    "--GYM_PROXY_TRUSTED_PROXIES=127.0.0.1",
                    "--GYM_PROXY_ALLOWED_HOSTS=tracker.internal.test",
                    "--GYM_PROXY_SHARED_SECRET=" + SYNTH_PROXY_KEY,
                    "--" + entry.getKey()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(entry.getValue());
            assertThat(Files.notExists(neverCreatedLogDir)).isTrue();
        }

        // 2. Full real SpringApplication initialization for safe root INFO and WARN + harmless custom loggers -> inspect LoggerContext.
        LogbackLoggingSystem loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        try {
            int runIdx = 0;
            for (String rootLevel : java.util.List.of("INFO", "WARN")) {
                Path runLogDir = suiteDir.resolve("valid-" + (++runIdx));
                Files.createDirectories(runLogDir);
                SpringApplication app = new SpringApplication(PrivateProdConfig.class, MockConnectorConfig.class);
                app.setWebApplicationType(WebApplicationType.NONE);
                app.setAdditionalProfiles("private-prod");
                try (ConfigurableApplicationContext ctx = app.run(
                        "--spring.main.banner-mode=off",
                        "--GYM_LOG_DIR=" + runLogDir.toAbsolutePath(),
                        "--GYM_PROD_DB_HOST=db.internal.test",
                        "--GYM_PROD_DB_PORT=3306",
                        "--GYM_PROD_DB_SCHEMA=gym_private_synth",
                        "--GYM_PROD_DB_USER=gym_synth_app",
                        "--GYM_PROD_DB_PASSWORD=" + SYNTH_DB_PASS,
                        "--GYM_PROXY_TRUSTED_PROXIES=127.0.0.1",
                        "--GYM_PROXY_ALLOWED_HOSTS=tracker.internal.test",
                        "--GYM_PROXY_SHARED_SECRET=" + SYNTH_PROXY_KEY,
                        "--logging.level.root=" + rootLevel,
                        "--logging.level.com.example.harmless=DEBUG",
                        "--logging.level.org.acme.metrics=DEBUG")) {
                    LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
                    assertThat(loggerContext.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME).getEffectiveLevel())
                            .isEqualTo(Level.toLevel(rootLevel));

                    // Protected web / HTTP / codec hierarchy (explicit + descendant child loggers)
                    assertThat(loggerContext.getLogger("org.springframework.web").getEffectiveLevel()).isEqualTo(Level.ERROR);
                    assertThat(loggerContext.getLogger("org.springframework.web.servlet.DispatcherServlet").getEffectiveLevel())
                            .isEqualTo(Level.ERROR);
                    assertThat(loggerContext.getLogger("org.springframework.http").getEffectiveLevel()).isEqualTo(Level.ERROR);
                    assertThat(loggerContext.getLogger(
                            "org.springframework.http.converter.json.MappingJackson2HttpMessageConverter").getEffectiveLevel())
                            .isEqualTo(Level.ERROR);
                    assertThat(loggerContext.getLogger("org.springframework.core.codec").getEffectiveLevel())
                            .isEqualTo(Level.ERROR);

                    // Protected SQL / JDBC / Hibernate / jOOQ hierarchy
                    assertThat(loggerContext.getLogger("org.hibernate").getEffectiveLevel()).isEqualTo(Level.WARN);
                    for (String offLogger : java.util.List.of(
                            "org.hibernate.SQL",
                            "org.hibernate.SQL_SLOW",
                            "org.hibernate.orm.jdbc.bind",
                            "org.hibernate.orm.jdbc.extract",
                            "org.hibernate.engine.jdbc.spi.SqlExceptionHelper",
                            "org.hibernate.tool.hbm2ddl",
                            "org.springframework.jdbc.core",
                            "org.springframework.jdbc.core.JdbcTemplate",
                            "org.jooq",
                            "org.jooq.tools.LoggerListener")) {
                        assertThat(loggerContext.getLogger(offLogger).getEffectiveLevel())
                                .as("Effective level for %s", offLogger)
                                .isEqualTo(Level.OFF);
                    }

                    // Protected audit logger remains INFO + non-additive even under root=WARN
                    ch.qos.logback.classic.Logger auditLogger = loggerContext.getLogger(SecurityAuditLogger.LOGGER_NAME);
                    assertThat(auditLogger.getEffectiveLevel()).isEqualTo(Level.INFO);
                    assertThat(auditLogger.isInfoEnabled()).isTrue();
                    assertThat(auditLogger.isAdditive()).isFalse();

                    // Harmless unrelated custom loggers remain permitted
                    assertThat(loggerContext.getLogger("com.example.harmless").getEffectiveLevel()).isEqualTo(Level.DEBUG);
                    assertThat(loggerContext.getLogger("org.acme.metrics").getEffectiveLevel()).isEqualTo(Level.DEBUG);
                }
            }
        } finally {
            loggingSystem.cleanUp();
            Runnable shutdown = loggingSystem.getShutdownHandler();
            if (shutdown != null) {
                shutdown.run();
            }
            loggingSystem.cleanUp();
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), null, null);
        }
    }

    @Test
    void privateProdPoolConfiguresValidationTimeoutBelowConnectionTimeoutAndPreservesPoolDefaults() {
        PrivateProdConfig.ValidatedDatabaseSettings settings = new PrivateProdConfig.ValidatedDatabaseSettings(
                "db.internal.test",
                3306,
                "gym_private_synth",
                "gym_synth_app",
                SYNTH_DB_PASS,
                "VERIFY_IDENTITY",
                "jdbc:mysql://db.internal.test:3306/gym_private_synth?sslMode=VERIFY_IDENTITY&connectionTimeZone=UTC&allowLoadLocalInfile=false&allowPublicKeyRetrieval=false&connectTimeout=3000");

        HikariDataSource pool = PrivateProdConfig.createPool(settings);
        pool.validate();

        assertThat(pool.getConnectionTimeout()).isEqualTo(4_000L);
        assertThat(pool.getValidationTimeout()).isEqualTo(2_000L);
        assertThat(pool.getValidationTimeout()).isLessThan(pool.getConnectionTimeout());
        assertThat(pool.getMaximumPoolSize()).isEqualTo(10);
        assertThat(pool.getMinimumIdle()).isEqualTo(0);
        assertThat(pool.getIdleTimeout()).isEqualTo(600_000L);
        assertThat(pool.getMaxLifetime()).isEqualTo(1_800_000L);
        assertThat(pool.getKeepaliveTime()).isEqualTo(120_000L);
    }

    @Test
    void defaultProfileRetainsValidHikariCpDefaultsWithoutValidationTimeoutMismatch() throws Exception {
        java.util.List<PropertySource<?>> baseSources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        MockEnvironment defaultEnv = new MockEnvironment();
        baseSources.forEach(ps -> defaultEnv.getPropertySources().addLast(ps));

        Binder binder = Binder.get(defaultEnv);
        HikariConfig hikari = binder.bindOrCreate("spring.datasource.hikari", HikariConfig.class);
        hikari.setJdbcUrl("jdbc:mysql://127.0.0.1:3306/synthetic_test_schema");
        hikari.setUsername("synthetic_user");
        hikari.setPassword("synthetic_pass");
        hikari.validate();

        assertThat(hikari.getConnectionTimeout()).isEqualTo(30_000L);
        assertThat(hikari.getValidationTimeout()).isEqualTo(5_000L);
        assertThat(hikari.getValidationTimeout()).isLessThan(hikari.getConnectionTimeout());
        assertThat(hikari.getMaximumPoolSize()).isEqualTo(10);
        assertThat(hikari.getMinimumIdle()).isEqualTo(10);
        assertThat(hikari.getIdleTimeout()).isEqualTo(600_000L);
        assertThat(hikari.getMaxLifetime()).isEqualTo(1_800_000L);
        assertThat(hikari.getKeepaliveTime()).isEqualTo(120_000L);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MockConnectorConfig {
        @Bean
        PrivateProdConfig.DataSourceConnector mockConnector() {
            return settings -> mock(HikariDataSource.class);
        }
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
                        "GYM_LOG_DIR=" + tempLogDir.toAbsolutePath(),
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
