package com.gymtracker.mysqlrehearsal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.GymTrackerApplication;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.PASSWORD;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.assertFixtureCollations;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.assertLegacyLogins;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.seedLegacyAccounts;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.assertFailedHistory;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.flyway;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.history;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.restore;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.snapshot;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.structure;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GeneratedIdentityApplicationRehearsal {
    private static final String V2 = "V2__enforce_legacy_account_uniqueness.sql";
    private static final String UNAVAILABLE = "Registration is temporarily unavailable";
    private static final ObjectMapper JSON = new ObjectMapper();

    @SpringBootTest(classes = {GymTrackerApplication.class, RaceConfiguration.class}, properties =
            "spring.config.location=classpath:/mysql-rehearsal/strategy-b-application.yml")
    @AutoConfigureMockMvc
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
    abstract static class MigratedApplication {
        @Autowired MockMvc mvc;
        @Autowired DataSource source;
    }

    @Nested
    @ContextConfiguration(initializers = FreshApplication.class)
    class Fresh extends MigratedApplication {
        @Autowired RaceEncoder raceEncoder;

        @Test
        void bootsAgainstGeneratedColumnsWithFullLengthIndexesAndValidFlywayHistory() throws IOException {
            var jdbc = new JdbcTemplate(source);
            assertGeneratedIndexes(jdbc);
            var original = history(jdbc);
            assertThat(original).extracting(row -> row.get("version")).containsExactly("1", "2");
            assertThat(original).allSatisfy(row -> {
                assertThat(row).containsEntry("type", "SQL").containsEntry("success", true);
                assertThat(row.get("checksum")).isInstanceOf(Number.class);
            });
            var staged = stageMigrations(new VerifiedMysql());
            var flyway = flyway(source, staged, "2");
            flyway.validate();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(history(jdbc)).isEqualTo(original);
            Files.writeString(staged.resolve(V2), "\n-- Synthetic checksum change\n", java.nio.file.StandardOpenOption.APPEND);
            var mismatch = flyway(source, staged, "2").validateWithResult();
            assertThat(mismatch.validationSuccessful).isFalse();
            assertThat(mismatch.invalidMigrations).anySatisfy(migration ->
                    assertThat(migration.errorDetails.errorCode).isEqualTo(org.flywaydb.core.api.CoreErrorCode.CHECKSUM_MISMATCH));
        }

        @Test
        void persistsIdentifiersThatDifferOnlyAtTheEndOfMaximumLengthInputs() throws Exception {
            String username = "\u0131".repeat(254);
            String emailPrefix = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(56);
            for (String suffix : List.of("z", "y")) {
                register(mvc, new Account(username + suffix, emailPrefix + ".tes" + suffix))
                        .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value(username + suffix));
            }
            var jdbc = new JdbcTemplate(source);
            assertThat(jdbc.queryForList("SELECT CHAR_LENGTH(username_identity) FROM users WHERE username IN (?,?)", Integer.class,
                    username + "z", username + "y")).containsExactly(255, 255);
            assertThat(jdbc.queryForList("SELECT CHAR_LENGTH(email_identity) FROM users WHERE email IN (?,?)", Integer.class,
                    emailPrefix + ".tesz", emailPrefix + ".tesy")).containsExactly(254, 254);
        }

        @ParameterizedTest
        @EnumSource(Collision.class)
        void exposesOneCreatedAndOneSanitizedConflictThroughRealJpaAndHttp(Collision collision) throws Exception {
            var jdbc = new JdbcTemplate(source);
            int before = countUsers(jdbc);
            var workers = Executors.newFixedThreadPool(2);
            raceEncoder.arm();
            List<MvcResult> results;
            try {
                var left = workers.submit(() -> register(mvc, collision.left).andReturn());
                var right = workers.submit(() -> register(mvc, collision.right).andReturn());
                results = List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
            } finally {
                raceEncoder.disarm();
                workers.shutdownNow();
                assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            }
            assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
            var written = results.stream().filter(result -> result.getResponse().getStatus() == 201).findFirst().orElseThrow();
            var conflict = results.stream().filter(result -> result.getResponse().getStatus() == 409).findFirst().orElseThrow();
            assertSafeError(conflict, 409, collision.message);
            assertThat(countUsers(jdbc)).isEqualTo(before + 1);
            var body = JSON.readTree(written.getResponse().getContentAsByteArray());
            assertThat(body.has("password")).isFalse();
            long id = body.get("id").asLong();
            assertThat(id).isPositive();
            var row = jdbc.queryForMap("SELECT username,email,password,username_identity,email_identity FROM users WHERE id=?", id);
            assertThat(row.get("username")).isEqualTo(body.get("username").asText());
            assertThat(row.get("email")).isEqualTo(body.get("email").asText());
            assertThat(row.get("username_identity")).isNotNull();
            assertThat(row.get("email_identity")).isNotNull();
            assertThat(new BCryptPasswordEncoder().matches(PASSWORD, (String) row.get("password"))).isTrue();
            if (!collision.message.startsWith("Email")) {
                for (Account account : List.of(collision.left, collision.right)) {
                    login(mvc, account.username).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                            .andExpect(jsonPath("$.password").doesNotExist());
                }
            }
        }

        @Test
        void unrelatedUniqueAndCheckViolationsReturnSafe500WithoutPartialWrites() throws Exception {
            var jdbc = new JdbcTemplate(source);
            jdbc.execute("""
                    ALTER TABLE users
                        ADD COLUMN external_fixture VARCHAR(16) AS
                            (CASE WHEN LEFT(username,8)='External' THEN 'reserved' ELSE NULL END) VIRTUAL,
                        ADD UNIQUE INDEX uq_users_external_fixture (external_fixture),
                        ADD CONSTRAINT ck_users_rehearsal_name CHECK (username <> 'RejectedByCheck')
                    """);
            register(mvc, new Account("ExternalFirst", "external-first@example.test")).andExpect(status().isCreated());
            int before = countUsers(jdbc);
            var unrelatedIndex = register(mvc, new Account("ExternalSecond", "external-second@example.test"))
                    .andExpect(status().isInternalServerError()).andReturn();
            assertSafeError(unrelatedIndex, 500, UNAVAILABLE);
            var unrelatedCheck = register(mvc, new Account("RejectedByCheck", "external-check@example.test"))
                    .andExpect(status().isInternalServerError()).andReturn();
            assertSafeError(unrelatedCheck, 500, UNAVAILABLE);
            assertThat(countUsers(jdbc)).isEqualTo(before);
        }
    }

    @Nested
    @ContextConfiguration(initializers = LegacyApplication.class)
    class Legacy extends MigratedApplication {
        @Test
        void upgradedApplicationPreservesAliasLoginSessionsCsrfAndTrackingOwners() throws Exception {
            var jdbc = new JdbcTemplate(source);
            assertGeneratedIndexes(jdbc);
            assertThat(history(jdbc)).extracting(row -> row.get("type")).containsExactly("BASELINE", "SQL");
            assertThat(flyway(source, stageMigrations(new VerifiedMysql()), "2").migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForMap("EXPLAIN SELECT id,email,password,username FROM users WHERE UPPER(username)=UPPER(?)", "Alice"))
                    .containsEntry("key", "uq_users_username_identity");
            assertThat(jdbc.queryForMap("EXPLAIN SELECT id FROM users WHERE UPPER(email)=UPPER(?)", "alice@example.test"))
                    .containsEntry("key", "uq_users_email_identity");
            assertLegacyLogins(mvc);
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(request(Map.of("username", "Alice", "password", PASSWORD))))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(request(Map.of("username", "Alice", "password", "Incorrect legacy credentials"))))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Invalid username or password"));
            var alice = sessionFor(mvc, " ALICE ", 17);
            var cafe = sessionFor(mvc, "CAFE", 18);
            for (String endpoint : List.of("workout-logs", "exercise-sets", "nutrition-logs", "body-weight-logs")) {
                assertOnlyOwnerRecord(mvc, endpoint, alice, 17);
                assertOnlyOwnerRecord(mvc, endpoint, cafe, 18);
            }
            mvc.perform(delete("/api/exercise-sets/18").session(alice).with(csrf())).andExpect(status().isNotFound());
            assertOnlyOwnerRecord(mvc, "exercise-sets", cafe, 18);
            mvc.perform(get("/api/auth/me").session(cafe)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.username").value("Café")).andExpect(jsonPath("$.password").doesNotExist());
            mvc.perform(post("/api/auth/logout").session(cafe)).andExpect(status().isForbidden());
            mvc.perform(post("/api/auth/logout").session(cafe).with(csrf())).andExpect(status().isNoContent());
            assertThat(cafe.isInvalid()).isTrue();
            mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void preflightRejectsSchemaDriftAndUppercaseCollisionsBeforeBaseline() throws IOException {
        var mysql = new VerifiedMysql();
        var staged = stageMigrations(mysql);
        var drift = new JdbcTemplate(legacySchema(mysql, "strategy_b_drift"));
        drift.execute("ALTER TABLE users MODIFY username VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin");
        assertThatThrownBy(() -> requireBaselineStructure(mysql, staged, drift)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Legacy fixture does not match the approved V1 schema");
        assertThat(historyTableCount(drift)).isZero();

        var dirtySource = legacySchema(mysql, "strategy_b_dirty");
        var dirty = new JdbcTemplate(dirtySource);
        requireBaselineStructure(mysql, staged, dirty);
        seedLegacyAccounts(dirty);
        dirty.update("INSERT INTO users (username,email,password) VALUES (?,?,?)", "\u0131a", "\u0131a@example.test",
                new BCryptPasswordEncoder().encode(PASSWORD));
        var before = snapshot(dirty, false);
        assertThatThrownBy(() -> requireCleanIdentifiers(dirty)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Identifier duplicates found under legacy lookup: username groups=1, email groups=1");
        assertThat(historyTableCount(dirty)).isZero();

        // Bypass preflight only here to show that MySQL itself refuses unsafe V2 and records the failure.
        flyway(dirtySource, staged, "1").baseline();
        assertThatThrownBy(() -> flyway(dirtySource, staged, "2").migrate()).isInstanceOf(FlywayException.class);
        assertFailedHistory(dirty, "2");
        assertThat(snapshot(dirty, false)).isEqualTo(before);
        assertThat(generatedColumns(dirty)).isEmpty();
        assertThat(accountIndexes(dirty)).isEmpty();
    }

    @Test
    void failureAfterCommittedDdlIsVisibleAndDisposableSnapshotRestores() throws IOException {
        var mysql = new VerifiedMysql();
        var staged = stageMigrations(mysql);
        var source = mysql.dataSource("strategy_b_partial");
        var jdbc = new JdbcTemplate(source);
        migrateFresh(source, staged);
        seedLegacyAccounts(jdbc);
        var savedRows = snapshot(jdbc, false);
        var savedHistory = history(jdbc);
        var savedStructure = structure(jdbc);
        Files.writeString(staged.resolve("V3__synthetic_failure.sql"), """
                ALTER TABLE users ADD COLUMN strategy_b_recovery_marker INT;
                ALTER TABLE users ADD COLUMN strategy_b_recovery_marker INT;
                """);
        assertThatThrownBy(() -> flyway(source, staged, "3").migrate()).isInstanceOf(FlywayException.class);
        assertFailedHistory(jdbc, "3");
        assertThat(recoveryMarkers(jdbc)).isEqualTo(1);
        assertThat(snapshot(jdbc, false)).isEqualTo(savedRows);
        assertGeneratedIndexes(jdbc);

        var restoredSource = mysql.dataSource("strategy_b_restore");
        var cleanMigrations = stageMigrations(mysql);
        migrateFresh(restoredSource, cleanMigrations);
        var restored = new JdbcTemplate(restoredSource);
        restore(restored, savedRows);
        assertThat(snapshot(restored, false)).isEqualTo(savedRows);
        assertThat(history(restored)).isEqualTo(savedHistory);
        assertThat(structure(restored)).isEqualTo(savedStructure);
        assertThat(recoveryMarkers(restored)).isZero();
        assertGeneratedIndexes(restored);
        flyway(restoredSource, cleanMigrations, "2").validate();
        assertThat(flyway(restoredSource, cleanMigrations, "2").migrate().migrationsExecuted).isZero();
    }

    abstract static class VerifiedApplication implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        static final String UNUSABLE_JDBC_URL = "jdbc:invalid:use-the-verified-mysql-test-bean";

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            var env = context.getEnvironment();
            String url = env.getProperty("spring.datasource.url");
            if (!"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                    || !"never".equals(env.getProperty("spring.sql.init.mode"))
                    || !"false".equals(env.getProperty("spring.flyway.enabled"))
                    || (url != null && !UNUSABLE_JDBC_URL.equals(url))) {
                throw new IllegalStateException("Missing isolated Boot configuration or unexpected datasource URL");
            }
            try {
                var mysql = new VerifiedMysql();
                var source = prepare(mysql, stageMigrations(mysql));
                context.getBeanFactory().registerSingleton("dataSource", source);
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot prepare the disposable Strategy B migration", failure);
            }
        }

        abstract DataSource prepare(VerifiedMysql mysql, Path staged);
    }

    static class FreshApplication extends VerifiedApplication {
        @Override
        DataSource prepare(VerifiedMysql mysql, Path staged) {
            var source = mysql.dataSource("strategy_b_fresh");
            migrateFresh(source, staged);
            return source;
        }
    }

    static class LegacyApplication extends VerifiedApplication {
        @Override
        DataSource prepare(VerifiedMysql mysql, Path staged) {
            return upgradeLegacy(mysql, staged, "strategy_b_legacy");
        }
    }

    static DataSource upgradeLegacy(VerifiedMysql mysql, Path staged, String fixture) {
        var source = legacySchema(mysql, fixture);
        var jdbc = new JdbcTemplate(source);
        requireBaselineStructure(mysql, staged, jdbc);
        seedLegacyAccounts(jdbc);
        jdbc.update("UPDATE exercise_sets SET weight=35.25 WHERE id=18");
        var before = snapshot(jdbc, false);
        var report = UpgradePreflight.inspect(source);
        report.requireCleanLegacy();
        var baseline = flyway(source, staged, "1");
        assertThatThrownBy(baseline::migrate).isInstanceOf(FlywayException.class).hasMessageContaining("baseline");
        assertThat(historyTableCount(jdbc)).isZero();
        baseline.baseline();
        var target = flyway(source, staged, "2");
        assertThat(target.migrate().migrationsExecuted).isEqualTo(1);
        target.validate();
        assertThat(snapshot(jdbc, false)).isEqualTo(before);
        return source;
    }

    static Path stageMigrations(VerifiedMysql mysql) throws IOException {
        var path = Files.createTempDirectory(mysql.directory, "strategy-b-");
        Files.copy(Path.of("migration-review", "drafts", "V1__legacy_schema.sql.draft"), path.resolve("V1__legacy_schema.sql"));
        Files.copy(Path.of("migration-review", "strategy-b", V2), path.resolve(V2));
        return path;
    }

    static DataSource legacySchema(VerifiedMysql mysql, String fixture) {
        var source = mysql.dataSource(fixture);
        new ResourceDatabasePopulator(new ClassPathResource("mysql-rehearsal/legacy.sql")).execute(source);
        return source;
    }

    private static void migrateFresh(DataSource source, Path staged) {
        assertThat(flyway(source, staged, "1").migrate().migrationsExecuted).isEqualTo(1);
        var jdbc = new JdbcTemplate(source);
        assertFixtureCollations(jdbc);
        requireCleanIdentifiers(jdbc);
        assertThat(flyway(source, staged, "2").migrate().migrationsExecuted).isEqualTo(1);
    }

    private static void requireBaselineStructure(VerifiedMysql mysql, Path staged, JdbcTemplate legacy) {
        var reference = mysql.dataSource("strategy_b_reference");
        flyway(reference, staged, "1").migrate();
        if (!structure(legacy).equals(structure(new JdbcTemplate(reference)))) {
            throw new IllegalStateException("Legacy fixture does not match the approved V1 schema");
        }
        assertFixtureCollations(legacy);
    }

    private static void requireCleanIdentifiers(JdbcTemplate jdbc) {
        var counts = jdbc.queryForMap("""
                SELECT (SELECT COUNT(*) FROM (SELECT UPPER(username) FROM users WHERE username IS NOT NULL
                    GROUP BY UPPER(username) HAVING COUNT(*) > 1) AS usernames) AS username_groups,
                    (SELECT COUNT(*) FROM (SELECT UPPER(email) FROM users WHERE email IS NOT NULL
                    GROUP BY UPPER(email) HAVING COUNT(*) > 1) AS emails) AS email_groups
                """);
        long usernames = ((Number) counts.get("username_groups")).longValue();
        long emails = ((Number) counts.get("email_groups")).longValue();
        if (usernames != 0 || emails != 0) {
            throw new IllegalStateException("Identifier duplicates found under legacy lookup: username groups="
                    + usernames + ", email groups=" + emails);
        }
    }

    static void assertGeneratedIndexes(JdbcTemplate jdbc) {
        assertThat(generatedColumns(jdbc)).hasSize(2).allSatisfy(column -> {
            assertThat(column).containsEntry("is_nullable", "YES").containsEntry("character_set_name", "utf8mb4")
                    .containsEntry("collation_name", "utf8mb4_0900_ai_ci").containsEntry("extra", "VIRTUAL GENERATED");
            assertThat(((Number) column.get("character_maximum_length")).intValue()).isEqualTo(255);
            String field = column.get("column_name").toString().replace("_identity", "");
            assertThat(column.get("generation_expression").toString().replace("`", ""))
                    .matches("(?i)(upper|ucase)\\(" + field + "\\)");
        });
        assertThat(accountIndexes(jdbc)).hasSize(2).allSatisfy(row -> {
            assertThat(row.get("index_name")).isEqualTo("uq_users_" + row.get("column_name"));
            assertThat(((Number) row.get("non_unique")).intValue()).isZero();
            assertThat(((Number) row.get("seq_in_index")).intValue()).isEqualTo(1);
            assertThat(row.get("sub_part")).isNull();
        });
    }

    private static List<Map<String, Object>> generatedColumns(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT column_name,is_nullable,character_set_name,collation_name,extra,"
                + "character_maximum_length,generation_expression FROM information_schema.columns WHERE table_schema=DATABASE() "
                + "AND table_name='users' AND column_name IN ('username_identity','email_identity')");
    }

    private static List<Map<String, Object>> accountIndexes(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT index_name,column_name,non_unique,seq_in_index,sub_part FROM information_schema.statistics "
                + "WHERE table_schema=DATABASE() AND table_name='users' "
                + "AND index_name IN ('uq_users_username_identity','uq_users_email_identity')");
    }

    private static Integer historyTableCount(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
                + "AND table_name='flyway_schema_history'", Integer.class);
    }

    private static Integer recoveryMarkers(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                + "AND table_name='users' AND column_name='strategy_b_recovery_marker'", Integer.class);
    }

    private static int countUsers(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
    }

    private static void assertOnlyOwnerRecord(MockMvc mvc, String endpoint, MockHttpSession session, int id) throws Exception {
        var body = mvc.perform(get("/api/" + endpoint).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("\"password\"", PASSWORD, "$2a$", "$2b$", "$2y$");
    }

    private static MockHttpSession sessionFor(MockMvc mvc, String username, int accountId) throws Exception {
        var result = login(mvc, username).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(accountId))
                .andExpect(jsonPath("$.password").doesNotExist()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private static ResultActions login(MockMvc mvc, String username) throws Exception {
        return mvc.perform(post("/api/auth/login").secure(true).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request(Map.of("username", username, "password", PASSWORD))));
    }

    private static ResultActions register(MockMvc mvc, Account account) throws Exception {
        return mvc.perform(post("/api/auth/register").secure(true).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request(Map.of("username", account.username, "email", account.email, "password", PASSWORD))));
    }

    private static byte[] request(Map<String, String> values) throws IOException {
        return JSON.writeValueAsBytes(values);
    }

    private static void assertSafeError(MvcResult result, int status, String message) throws IOException {
        assertThat(JSON.readTree(result.getResponse().getContentAsByteArray()))
                .isEqualTo(JSON.valueToTree(Map.of("status", status, "message", message, "error", message)));
    }

    record Account(String username, String email) { }

    enum Collision {
        CASE_USERNAME(new Account("RaceCase", "case-a@example.test"), new Account("RACECASE", "case-b@example.test"), false),
        CASE_EMAIL(new Account("RaceMailA", "SHARED@example.test"), new Account("RaceMailB", "shared@example.test"), true),
        COMBINING_ACCENT(new Account("CaféRace", "cafe-a@example.test"), new Account("Cafe\u0301Race", "cafe-b@example.test"), false),
        DOTLESS_I(new Account("iaRace", "ia-a@example.test"), new Account("\u0131aRace", "ia-b@example.test"), false),
        SHARP_S(new Account("StraßeRace", "street-a@example.test"), new Account("STRASSERACE", "street-b@example.test"), false),
        DOTLESS_EMAIL(new Account("RaceDotA", "ia@example.test"), new Account("RaceDotB", "\u0131a@example.test"), true);

        private final Account left;
        private final Account right;
        private final String message;

        Collision(Account left, Account right, boolean email) {
            this.left = left;
            this.right = right;
            this.message = email ? "Email is already in use" : "Username is already in use";
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RaceConfiguration {
        @Bean
        @Primary
        RaceEncoder raceEncoder(@Qualifier("passwordEncoder") PasswordEncoder delegate) {
            return new RaceEncoder(delegate);
        }
    }

    static class RaceEncoder implements PasswordEncoder {
        private final PasswordEncoder delegate;
        private volatile CyclicBarrier beforeWrite;

        RaceEncoder(PasswordEncoder delegate) {
            this.delegate = delegate;
        }

        void arm() {
            beforeWrite = new CyclicBarrier(2);
        }

        void disarm() {
            beforeWrite = null;
        }

        @Override
        public String encode(CharSequence rawPassword) {
            var barrier = beforeWrite;
            if (barrier != null) {
                try {
                    // Both real requests have completed their duplicate lookups before either can write.
                    barrier.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Registration rehearsal interrupted", failure);
                } catch (BrokenBarrierException | TimeoutException failure) {
                    throw new IllegalStateException("Both registrations must reach the write barrier", failure);
                }
            }
            return delegate.encode(rawPassword);
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            return delegate.matches(rawPassword, encodedPassword);
        }
    }
}
