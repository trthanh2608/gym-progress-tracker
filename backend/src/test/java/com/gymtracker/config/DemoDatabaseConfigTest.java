package com.gymtracker.config;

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
            "spring.datasource.jndi-name=java:comp/env/jdbc/GymTracker", "spring.datasource.username=root",
            "spring.jpa.hibernate.ddl-auto=update", "spring.sql.init.mode=always", "spring.flyway.enabled=true",
            "server.address=0.0.0.0", "server.servlet.session.cookie.secure=false",
            "server.forward-headers-strategy=framework", "gym.security.rate-limit.enabled=false"})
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
        customizer.customize(Map.of("hibernate.hbm2ddl.auto", "validate"));
        assertThatThrownBy(() -> customizer.customize(Map.of(
                "hibernate.hbm2ddl.auto", "validate", "jakarta.persistence.schema-generation.database.action", "create")))
                .hasMessage("Demo requires Hibernate validation only.");
    }

    private ApplicationContextRunner demo() {
        // Remove inherited launcher values so the missing-config tests are deterministic.
        return context.withSystemProperties("spring.datasource.url=jdbc:invalid:demo")
                .withPropertyValues("spring.profiles.active=demo", "GYM_DEMO_DB_SCHEMA=");
    }
}
