package com.gymtracker.mysqlrehearsal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.util.Map;

import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.APPROVAL;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.APPROVAL_VARIABLE;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.BLOCKED_TARGET;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.CREDENTIAL_FINDING;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.LEGACY_V1;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.REFERENCE;
import static com.gymtracker.mysqlrehearsal.CredentialAnomalyRehearsal.TARGET;
import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.legacySchema;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.PASSWORD;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.seedLegacyAccounts;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.restore;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.snapshot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = APPROVAL_VARIABLE, matches = APPROVAL)
class CredentialAnomalyRehearsalIT {
    private static final long UNSUPPORTED_ID = 50;
    private static final String UNSUPPORTED_LOGIN = "unsupported-fixture";
    private static final String UNSUPPORTED_VALUE = "Synthetic unsupported credential!";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static VerifiedMysql mysql;
    private static CredentialAnomalyRehearsal approved;

    @BeforeAll
    static void prepareIndependentSyntheticCopies() throws Exception {
        mysql = new VerifiedMysql();
        new ResourceDatabasePopulator(new FileSystemResource("migration-review/drafts/V1__legacy_schema.sql.draft"))
                .execute(mysql.dataSource(LEGACY_V1));
        var reference = new JdbcTemplate(legacySchema(mysql, REFERENCE));
        seedLegacyAccounts(reference);
        reference.update("INSERT INTO users (id, username, email, password) VALUES (?, ?, ?, ?)",
                UNSUPPORTED_ID, UNSUPPORTED_LOGIN, "unsupported-fixture@example.test", UNSUPPORTED_VALUE);
        reference.update("INSERT INTO workout_logs (id,user_id,exercise_id,workout_date) VALUES (50,50,7,'2026-01-02')");
        reference.update("INSERT INTO exercise_sets (id,workout_log_id,set_number,weight,reps) VALUES (50,50,1,23.5,8)");
        reference.update("INSERT INTO nutrition_logs (id,user_id,log_date,calories,protein,carbs,fat) "
                + "VALUES (50,50,'2026-01-02',2200,130,250,65)");
        reference.update("INSERT INTO body_weight_logs (id,user_id,log_date,weight) VALUES (50,50,'2026-01-02',60.25)");

        var syntheticBackup = snapshot(reference, false);
        approved = CredentialAnomalyRehearsal.approveSyntheticFixture(mysql, APPROVAL);
        for (String fixture : new String[]{TARGET, BLOCKED_TARGET}) {
            restore(new JdbcTemplate(legacySchema(mysql, fixture)), syntheticBackup);
        }
    }

    @Test
    void strictGateRejectsButApprovedEvidenceAllowsOneSyntheticMigration() throws Exception {
        var source = mysql.dataSource(TARGET);
        var report = UpgradePreflight.inspect(source);
        assertThat(report.findings()).containsExactlyEntriesOf(Map.of(CREDENTIAL_FINDING, 1L));
        assertThatThrownBy(report::requireCleanLegacy).hasMessageContaining("Read-only preflight blocked upgrade");
        assertThatThrownBy(() -> CredentialAnomalyRehearsal.approveSyntheticFixture(mysql, ""))
                .hasMessageContaining("Explicit approval");
        assertThatThrownBy(() -> approved.requireReady(REFERENCE)).hasMessageContaining("Unapproved");
        approved.requireReady(TARGET);
        assertAuthentication(source);

        approved.migrateSyntheticFixture();

        assertAuthentication(source);
        approved.verifyAfterMigration();
        assertThat(UpgradePreflight.inspect(source).findings()).containsExactlyEntriesOf(Map.of(CREDENTIAL_FINDING, 1L));
        assertThatThrownBy(() -> approved.requireReady(TARGET)).hasMessageContaining("Legacy structure");

        var jdbc = new JdbcTemplate(source);
        jdbc.update("UPDATE users SET password = ? WHERE id = ?", "Synthetic changed credential", UNSUPPORTED_ID);
        try {
            assertThatThrownBy(approved::verifyAfterMigration).hasMessageContaining("credential bytes differ");
        } finally {
            jdbc.update("UPDATE users SET password = ? WHERE id = ?", UNSUPPORTED_VALUE, UNSUPPORTED_ID);
        }
        jdbc.update("UPDATE workout_logs SET user_id = 17 WHERE id = 50");
        try {
            assertThatThrownBy(approved::verifyAfterMigration).hasMessageContaining("ownership differ");
        } finally {
            jdbc.update("UPDATE workout_logs SET user_id = 50 WHERE id = 50");
        }
        approved.verifyAfterMigration();
    }

    @Test
    void rejectsExtraOrReplacementAnomalyAndStructuralBlockers() {
        var jdbc = new JdbcTemplate(mysql.dataSource(BLOCKED_TARGET));
        approved.requireReady(BLOCKED_TARGET);
        var validHash = jdbc.queryForObject("SELECT password FROM users WHERE id = 17", String.class);
        jdbc.update("UPDATE users SET password = ? WHERE id = ?", validHash, UNSUPPORTED_ID);
        try {
            assertBlockedByFindings();
        } finally {
            jdbc.update("UPDATE users SET password = ? WHERE id = ?", UNSUPPORTED_VALUE, UNSUPPORTED_ID);
        }
        jdbc.update("UPDATE users SET password = ? WHERE id = 17", UNSUPPORTED_VALUE);
        try {
            assertBlockedByFindings();
            // Still exactly one anomaly, now on a different account.
            jdbc.update("UPDATE users SET password = ? WHERE id = ?", validHash, UNSUPPORTED_ID);
            assertThatThrownBy(() -> approved.requireReady(BLOCKED_TARGET)).hasMessageContaining("credential bytes differ");
        } finally {
            jdbc.update("UPDATE users SET password = ? WHERE id = 17", validHash);
            jdbc.update("UPDATE users SET password = ? WHERE id = ?", UNSUPPORTED_VALUE, UNSUPPORTED_ID);
        }
        for (String column : new String[]{"username", "email"}) {
            jdbc.update("INSERT INTO users (id,username,email,password) VALUES (51,?,?,?)",
                    column.equals("username") ? "aLiCe" : "duplicate-test",
                    column.equals("email") ? "alice@example.test" : "duplicate-test@example.test", validHash);
            try {
                assertBlockedByFindings();
            } finally {
                jdbc.update("DELETE FROM users WHERE id = 51");
            }
        }

        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("SET SESSION foreign_key_checks = 0");
                try {
                    statement.executeUpdate("INSERT INTO nutrition_logs (id,user_id,log_date,calories,protein,carbs,fat) "
                            + "VALUES (51,999999,'2026-01-02',1,1,1,1)");
                } finally {
                    statement.execute("SET SESSION foreign_key_checks = 1");
                }
            }
            return null;
        });
        try {
            assertBlockedByFindings();
        } finally {
            jdbc.update("DELETE FROM nutrition_logs WHERE id = 51");
        }
        approved.requireReady(BLOCKED_TARGET);

        jdbc.execute("ALTER TABLE users MODIFY username VARCHAR(255) COLLATE utf8mb4_bin");
        try {
            assertThatThrownBy(() -> approved.requireReady(BLOCKED_TARGET)).hasMessageContaining("Unexpected preflight collation");
        } finally {
            jdbc.execute("ALTER TABLE users MODIFY username VARCHAR(255) COLLATE utf8mb4_0900_ai_ci");
        }
        jdbc.execute("ALTER TABLE workout_logs MODIFY workout_date DATE NOT NULL");
        try {
            assertThatThrownBy(() -> approved.requireReady(BLOCKED_TARGET)).hasMessageContaining("Legacy structure");
        } finally {
            jdbc.execute("ALTER TABLE workout_logs MODIFY workout_date DATE NULL");
        }
        jdbc.execute("CREATE TABLE flyway_schema_history (id INT PRIMARY KEY)");
        // The launcher disposes of this schema. The fixture user has no DROP privilege.
        assertThatThrownBy(() -> approved.requireReady(BLOCKED_TARGET)).hasMessageContaining("Existing migration history");
    }

    private static void assertBlockedByFindings() {
        assertThatThrownBy(() -> approved.requireReady(BLOCKED_TARGET)).hasMessageContaining("Preflight findings differ");
    }

    private static void assertAuthentication(DataSource source) throws Exception {
        try (var application = new LegacyJpaAuth(source)) {
            for (var account : Map.of("aLiCe", 17, "CAFE", 18, "STRASSE", 19, "IA", 20, "A\u030angstro\u0308m", 21).entrySet()) {
                application.mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                .content(JSON.writeValueAsBytes(Map.of("username", account.getKey(), "password", PASSWORD))))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(account.getValue()))
                        .andExpect(jsonPath("$.password").doesNotExist());
            }
            for (String credential : new String[]{UNSUPPORTED_VALUE, PASSWORD}) {
                application.mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                .content(JSON.writeValueAsBytes(Map.of("username", UNSUPPORTED_LOGIN, "password", credential))))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.message").value("Invalid username or password"));
            }
        }
    }
}
