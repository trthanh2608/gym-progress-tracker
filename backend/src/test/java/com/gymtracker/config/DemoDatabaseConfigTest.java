package com.gymtracker.config;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoDatabaseConfigTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(DemoDatabaseConfig.class);

    @Test
    void demoIsOptIn() {
        context.run(app -> assertThat(app).doesNotHaveBean(DemoDatabaseConfig.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEMA", "USER", "PASSWORD", "UUID", "PORT", "DATADIR"})
    void missingConfigurationPreventsStartup(String missing) {
        demo().withPropertyValues("GYM_DEMO_DB_SCHEMA=gym_demo_0123456789abcdef",
                        "GYM_DEMO_DB_USER=gym_demo_app_0123456789abcdef",
                        "GYM_DEMO_DB_PASSWORD=0123456789abcdef0123456789abcdef",
                        "GYM_DEMO_DB_UUID=01234567-89ab-cdef-0123-456789abcdef",
                        "GYM_DEMO_DB_PORT=53306", "GYM_DEMO_DB_DATADIR=unused",
                        "GYM_DEMO_DB_" + missing + "=")
                .run(app -> assertThat(app.getStartupFailure())
                        .hasRootCauseMessage("Missing or invalid GYM_DEMO_DB_" + missing + "."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"gym_tracker", "GYM_TRACKER", "unexpected",
            "gym_demo_0123456789abcdef?createDatabaseIfNotExist=true"})
    void refusesNonDemoSchemaBeforeConnecting(String schema) {
        demo().withPropertyValues("GYM_DEMO_DB_SCHEMA=" + schema)
                .run(app -> assertThat(app.getStartupFailure())
                        .hasRootCauseMessage("Missing or invalid GYM_DEMO_DB_SCHEMA."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring.datasource.url=jdbc:mysql://127.0.0.1:3306/gym_tracker",
            "spring.datasource.jndi-name=java:comp/env/jdbc/GymTracker",
            "spring.datasource.jndiName=java:comp/env/jdbc/GymTracker",
            "spring.datasource.username=root",
            "spring.jpa.hibernate.ddl-auto=update",
            "spring.jpa.hibernate.ddlAuto=update",
            "spring.jpa.generateDdl=true",
            "spring.jpa.show-sql=true",
            "spring.jpa.showSql=true",
            "spring.jpa.properties.hibernate.show_sql=true",
            "spring.jpa.properties.hibernate.hbm2ddl.import_files=evil.sql",
            "spring.jpa.properties.jakarta.persistence.sql-load-script-source=evil.sql",
            "spring.jpa.properties.javax.persistence.sql-load-script-source=evil.sql",
            "spring.jpa.properties.hibernate.log_slow_query=1",
            "spring.jpa.properties.hibernate.schema_management_tool=custom",
            "spring.jpa.properties.jakarta.persistence.create-database-schemas=true",
            "spring.jpa.properties.jakarta.persistence.schema-generation-connection=ds",
            "spring.jpa.properties.jakarta.persistence.jtaDataSource=ds",
            "spring.jpa.properties.javax.persistence.nonJtaDataSource=ds",
            "spring.sql.init.mode=always", "spring.flyway.enabled=true",
            "server.address=0.0.0.0",
            "server.servlet.session.cookie.secure=false",
            "server.servlet.session.cookie.httpOnly=false",
            "server.servlet.session.cookie.sameSite=none",
            "server.servlet.session.cookie.name=SID",
            "server.servlet.session.cookie.path=/api",
            "server.servlet.session.tracking-modes=url",
            "server.servlet.session.tracking-modes=cookie,url",
            "server.servlet.session.timeout=0s",
            "server.forward-headers-strategy=",
            "server.forward-headers-strategy=framework",
            "server.forwardHeadersStrategy=framework",
            "server.forward-headers-strategy=native",
            "server.tomcat.remoteip.remote-ip-header=X-Forwarded-For",
            "gym.security.rate-limit.enabled=false",
            "gym.security.rateLimit.enabled=false"})
    void refusesUnsafeOverridesBeforeConnecting(String override) {
        demo().withPropertyValues(override)
                .run(app -> assertThat(app.getStartupFailure()).hasRootCauseMessage("Unsafe demo profile or datasource override."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"cutover", "private-prod"})
    void refusesCombiningDemoWithCutoverOrPrivateProd(String extraProfile) {
        demo().withPropertyValues("spring.profiles.active=demo," + extraProfile)
                .run(app -> assertThat(app.getStartupFailure())
                        .hasRootCauseMessage("Unsafe demo profile or datasource override."));
    }

    @Test
    void rejectsAlternateHibernateSchemaGenerationSettings() {
        var customizer = new DemoDatabaseConfig().demoSchemaValidation();
        customizer.customize(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.show_sql", "false",
                "hibernate.jdbc.time_zone", "UTC"));
        for (Map<String, Object> unsafe : java.util.List.<Map<String, Object>>of(
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.schema-generation.database.action", "create"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.hbm2ddl.import_files", "evil.sql"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.sql-load-script-source", "evil.sql"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.show_sql", "true"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.show_sql", "TRUE"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.log_slow_query", "1"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.schema_management_tool", "custom"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.create-database-schemas", "true"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.schema-generation-connection", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.jtaDataSource", "ds"),
                Map.of("hibernate.hbm2ddl.auto", "validate", "javax.persistence.nonJtaDataSource", "ds"))) {
            assertThatThrownBy(() -> customizer.customize(unsafe))
                    .hasMessage("Demo requires Hibernate validation only.");
        }
    }

    @Test
    void demoPoolConfiguresValidationTimeoutBelowConnectionTimeoutAndPreservesPoolDefaults() {
        HikariDataSource pool = DemoDatabaseConfig.createPool(
                "jdbc:mysql://127.0.0.1:53306/gym_demo_0123456789abcdef?sslMode=REQUIRED&connectionTimeZone=UTC&allowLoadLocalInfile=false&connectTimeout=3000",
                "gym_demo_app_0123456789abcdef",
                "0123456789abcdef0123456789abcdef");
        pool.validate();

        assertThat(pool.getConnectionTimeout()).isEqualTo(4_000L);
        assertThat(pool.getValidationTimeout()).isEqualTo(2_000L);
        assertThat(pool.getValidationTimeout()).isLessThan(pool.getConnectionTimeout());
        assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
        assertThat(pool.getMinimumIdle()).isEqualTo(0);
        assertThat(pool.getIdleTimeout()).isEqualTo(600_000L);
        assertThat(pool.getMaxLifetime()).isEqualTo(1_800_000L);
        assertThat(pool.getKeepaliveTime()).isEqualTo(120_000L);
    }

    private ApplicationContextRunner demo() {
        // Remove inherited launcher values so the missing-config tests are deterministic.
        return context.withSystemProperties("spring.datasource.url=jdbc:invalid:demo")
                .withPropertyValues("spring.profiles.active=demo", "GYM_DEMO_DB_SCHEMA=");
    }
}
