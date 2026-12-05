package com.gymtracker.mysqlrehearsal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.gymtracker.mysqlrehearsal.RehearsalRegistration.emailKey;
import static com.gymtracker.mysqlrehearsal.RehearsalRegistration.usernameKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MysqlFlywayRehearsal {
    private static final Path REVIEW = Path.of("migration-review");
    private static final List<String> TABLES = List.of("users", "exercises", "workout_logs", "exercise_sets", "nutrition_logs", "body_weight_logs");
    private static final String PASSWORD = "Synthetic rehearsed passphrase!";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static VerifiedMysql server;
    private static Path drafts;

    @BeforeAll
    static void stageReviewDrafts() throws IOException {
        server = new VerifiedMysql();
        drafts = Files.createDirectory(server.directory.resolve("approved-for-this-test"));
        try (var files = Files.list(REVIEW.resolve("drafts"))) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".sql.draft")).toList()) {
                Files.copy(file, drafts.resolve(file.getFileName().toString().replaceFirst("\\.draft$", "")));
            }
        }
    }

    @Test
    void rejectsMissingLauncherIdentityAndDevelopmentSchema() {
        assertThatThrownBy(() -> new VerifiedMysql(Map.of())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disposable launcher");
        assertThatThrownBy(() -> server.dataSource("gym_tracker")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown disposable fixture");
    }

    @Test
    void rehearsedKeysUseRootUppercaseAndUtf8WithNoUnicodeNormalization() {
        byte[] alice = "ALICE".getBytes(StandardCharsets.UTF_8);
        for (String input : List.of("Alice", "alice", "ALICE", "\t Alice \n", "\u2003Alice\u2003")) {
            assertThat(usernameKey(input)).containsExactly(alice);
        }
        assertThat(usernameKey("Alice\u00a0")).containsExactly("ALICE\u00a0".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("Straße")).containsExactly("STRASSE".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("Straße")).containsExactly(usernameKey("STRASSE"));
        assertThat(usernameKey("Straẞe")).containsExactly("STRAẞE".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("Straẞe")).isNotEqualTo(usernameKey("Straße"));
        assertThat(emailKey(" Straße@EXAMPLE.TEST ")).containsExactly(emailKey("STRASSE@example.test"));
        assertThat(emailKey("Straẞe@example.test")).containsExactly(emailKey("Straße@example.test"));
        assertThat(emailKey(" Alice@Example.Test ")).containsExactly("ALICE@EXAMPLE.TEST".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("café")).isNotEqualTo(usernameKey("cafe"));
        assertThat(usernameKey("café")).containsExactly("CAFÉ".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("cafe\u0301")).containsExactly("CAFE\u0301".getBytes(StandardCharsets.UTF_8));
        assertThat(usernameKey("café")).isNotEqualTo(usernameKey("cafe\u0301"));
        assertThat(usernameKey("İ")).isNotEqualTo(usernameKey("i"));
        assertThat(usernameKey("ı")).containsExactly(usernameKey("i"));
        assertThat(emailKey("İ@example.test")).containsExactly("I\u0307@EXAMPLE.TEST".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> usernameKey("\t ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> usernameKey("\ud800")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> usernameKey("\u0800".repeat(683))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account identifier is too long");
    }

    @Test
    void freshSchemaTracksVersionsChecksumsAndRefusesChecksumDrift() throws IOException {
        DataSource source = server.dataSource("fresh");
        var jdbc = new JdbcTemplate(source);
        var flyway = flyway(source, drafts, "3");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(3);
        assertTablesAndConstraints(jdbc);
        var original = history(jdbc);
        assertThat(original).extracting(row -> row.get("version")).containsExactly("1", "2", "3");
        assertThat(original).allSatisfy(row -> {
            assertThat(row.get("type")).isEqualTo("SQL");
            assertThat(row.get("checksum")).isInstanceOf(Number.class);
            assertThat(row.get("success")).isEqualTo(true);
        });
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(history(jdbc)).isEqualTo(original);

        var modified = copyDrafts("checksum-change");
        Files.writeString(modified.resolve("V3__require_unique_account_keys.sql"), "\n-- Synthetic edit\n",
                StandardOpenOption.APPEND);
        var result = flyway(source, modified, "3").validateWithResult();
        assertThat(result.validationSuccessful).isFalse();
        assertThat(result.invalidMigrations).anySatisfy(migration ->
                assertThat(migration.errorDetails.errorCode.name()).isEqualTo("CHECKSUM_MISMATCH"));
        assertThat(history(jdbc)).isEqualTo(original);
    }

    @Test
    void upgradesPopulatedSchemaAndDocumentsTheLegacyLoginCompatibilityGap() throws Exception {
        var source = server.dataSource("legacy");
        var jdbc = new JdbcTemplate(source);
        var reference = server.dataSource("reference");
        flyway(reference, drafts, "1").migrate();
        new ResourceDatabasePopulator(new ClassPathResource("mysql-rehearsal/legacy.sql")).execute(source);
        assertThat(structure(jdbc)).isEqualTo(structure(new JdbcTemplate(reference)));
        String hash = seed(jdbc);
        int accentedId;
        try (var legacy = new LegacyJpaAuth(source)) {
            var registered = register(legacy.mvc, "Café", "cafe@example.test", PASSWORD).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.password").doesNotExist()).andReturn();
            accentedId = JSON.readTree(registered.getResponse().getContentAsString()).get("id").asInt();
            login(legacy.mvc, "  CAFE  ").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(accentedId));
            login(legacy.mvc, "Cafe\u0301").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(accentedId));
            register(legacy.mvc, "cafe", "different@example.test", PASSWORD).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Username is already in use"));
            register(legacy.mvc, "Different", "café@example.test", PASSWORD).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Email is already in use"));
        }
        assertThat(preflight(source, "preflight_legacy.sql")).containsEntry("username.old_lookup", 0L)
                .containsEntry("email.old_lookup", 0L);
        var before = snapshot(jdbc, false);
        var staged = flyway(source, drafts, "2");
        assertThatThrownBy(staged::migrate).isInstanceOf(FlywayException.class).hasMessageContaining("baseline");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                + "AND table_name = 'flyway_schema_history'", Integer.class)).isZero();
        staged.baseline();
        assertThat(staged.migrate().migrationsExecuted).isEqualTo(1);
        backfill(jdbc);
        assertThat(preflight(source, "preflight_keys.sql").values()).containsOnly(0L);
        var flyway = flyway(source, drafts, "3");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(history(jdbc)).extracting(row -> row.get("type")).containsExactly("BASELINE", "SQL", "SQL");
        assertThat(history(jdbc)).extracting(row -> row.get("version")).containsExactly("1", "2", "3");
        assertThat(snapshot(jdbc, false)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT password FROM users WHERE id = 17", String.class)).isEqualTo(hash);
        assertTablesAndConstraints(jdbc);
        try (var auth = new RehearsalRegistration(source)) {
            login(auth, "  ALICE  ").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(17))
                    .andExpect(jsonPath("$.username").value("Alice"));
            login(auth, "CAFÉ").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(accentedId));
            for (String legacyAlias : List.of("  CAFE  ", "Cafe\u0301")) {
                login(auth, legacyAlias).andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.message").value("Invalid username or password"));
            }
            register(auth, "Different", "café@example.test", PASSWORD).andExpect(status().isCreated());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"duplicates", "missing"})
    void unsafeV3LeavesStagedColumnsAndRowsAndRecordsFailure(String fixture) throws Exception {
        var source = server.dataSource(fixture);
        var jdbc = new JdbcTemplate(source);
        flyway(source, drafts, "2").migrate();
        seed(jdbc);
        if (fixture.equals("duplicates")) {
            jdbc.update("INSERT INTO users (username, email) VALUES (?, ?)", " alice ", "ALICE@EXAMPLE.TEST");
            assertThat(preflight(source, "preflight_legacy.sql"))
                    .containsEntry("username.sql_space_and_case", 2L).containsEntry("email.old_lookup", 2L);
            assertThatThrownBy(() -> backfill(jdbc)).isInstanceOf(IllegalStateException.class)
                    .hasMessage("Synthetic backfill rejected colliding keys before writing");
            assertThat(preflight(source, "preflight_keys.sql")).containsEntry("username.missing_or_empty_key", 2L);
            // Simulate an operator attempting V3 with bad staged bytes despite the preflight.
            jdbc.update("UPDATE users SET username_key = ?, email_key = ?", usernameKey("Alice"), emailKey("alice@example.test"));
            assertThat(preflight(source, "preflight_keys.sql"))
                    .containsEntry("username.duplicate_key_rows", 2L).containsEntry("email.duplicate_key_rows", 2L);
        } else {
            assertThat(preflight(source, "preflight_keys.sql"))
                    .containsEntry("username.missing_or_empty_key", 1L).containsEntry("email.missing_or_empty_key", 1L);
        }
        var before = snapshot(jdbc, true);
        assertThatThrownBy(() -> flyway(source, drafts, "3").migrate()).isInstanceOf(FlywayException.class);
        assertFailedHistory(jdbc, "3");
        assertThat(jdbc.queryForList("SELECT is_nullable FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'users' AND column_name IN ('username_key','email_key')", String.class)).containsExactly("YES", "YES");
        assertThat(uniqueKeys(jdbc)).isEmpty();
        assertThat(snapshot(jdbc, true)).usingRecursiveComparison().isEqualTo(before);
    }

    @Test
    void detectsPartialDdlAndRestoresVerifiedSchemaAndLogicalSnapshot() throws IOException {
        var source = server.dataSource("partial");
        var jdbc = new JdbcTemplate(source);
        flyway(source, drafts, "2").migrate();
        seed(jdbc);
        backfill(jdbc);
        flyway(source, drafts, "3").migrate();
        var backup = snapshot(jdbc, true);
        var priorHistory = history(jdbc);
        var failure = copyDrafts("partial-ddl");
        Files.writeString(failure.resolve("V4__synthetic_partial_failure.sql"), """
                ALTER TABLE users ADD COLUMN rehearsal_marker INT;
                ALTER TABLE users ADD COLUMN rehearsal_marker INT;
                """);
        assertThatThrownBy(() -> flyway(source, failure, "4").migrate()).isInstanceOf(FlywayException.class);
        assertFailedHistory(jdbc, "4");
        assertThat(markerColumns(jdbc)).isEqualTo(1);

        var restoreSource = server.dataSource("restored");
        var restored = new JdbcTemplate(restoreSource);
        var flyway = flyway(restoreSource, drafts, "3");
        flyway.migrate();
        restore(restored, backup);
        assertThat(markerColumns(restored)).isZero();
        assertThat(snapshot(restored, true)).usingRecursiveComparison().isEqualTo(backup);
        assertThat(history(restored)).isEqualTo(priorHistory);
        assertTablesAndConstraints(restored);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void httpRegistrationAndLoginUseConsistentKeysAndSafelyHandleBothRaces() throws Exception {
        var source = server.dataSource("accounts");
        flyway(source, drafts, "3").migrate();
        var jdbc = new JdbcTemplate(source);
        try (var auth = new RehearsalRegistration(source)) {
            register(auth, "  Alice  ", " ALICE@EXAMPLE.TEST ", PASSWORD)
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("Alice"))
                    .andExpect(jsonPath("$.email").value("alice@example.test")).andExpect(jsonPath("$.password").doesNotExist());
            register(auth, "alice", "other@example.test", PASSWORD).andExpect(status().isConflict());
            register(auth, "NotValid", "bad-email", "short").andExpect(status().isBadRequest());
            login(auth, " ALICE ").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("Alice"));
            register(auth, "cafe", "plain@example.test", PASSWORD).andExpect(status().isCreated());
            register(auth, "café", "accent@example.test", PASSWORD).andExpect(status().isCreated());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE UPPER(username) = UPPER('cafe')", Integer.class)).isEqualTo(2);
            login(auth, "CAFÉ").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("café"));
            login(auth, "CAFE").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("cafe"));
            register(auth, "Straße", "street@example.test", PASSWORD).andExpect(status().isCreated());
            register(auth, "STRASSE", "another@example.test", PASSWORD).andExpect(status().isConflict());
            login(auth, "STRASSE").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("Straße"));
            assertThat(usernameKey("İ")).isNotEqualTo(usernameKey("i"));
            assertThat(usernameKey("café")).isNotEqualTo(usernameKey("cafe\u0301"));
            assertThat(usernameKey("Alice\u00a0")).isNotEqualTo(usernameKey("Alice"));

            race(auth, jdbc, "Username is already in use", () -> register(auth, "Racer", "left@example.test", PASSWORD),
                    () -> register(auth, "RACER", "right@example.test", PASSWORD));
            race(auth, jdbc, "Email is already in use", () -> register(auth, "RacerA", "same@example.test", PASSWORD),
                    () -> register(auth, "RacerB", "SAME@EXAMPLE.TEST", PASSWORD));
            // Different canonical bytes, but the fixture-only accent-insensitive index rejects this insert.
            jdbc.execute("ALTER TABLE users ADD UNIQUE INDEX uq_rehearsal_external_rule (email)");
            register(auth, "StorageFixture", "CAFÉ@example.test", PASSWORD).andExpect(status().isCreated());
            var error = register(auth, "NextFixture", "CAFE@example.test", PASSWORD).andExpect(status().isInternalServerError())
                    .andReturn().getResponse().getContentAsString();
            assertThat(JSON.readTree(error)).isEqualTo(JSON.valueToTree(Map.of("status", 500,
                    "message", "Registration is temporarily unavailable", "error", "Registration is temporarily unavailable")));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username='NextFixture'", Integer.class)).isZero();
            var encoder = new BCryptPasswordEncoder();
            assertThat(jdbc.queryForList("SELECT password FROM users", String.class))
                    .allSatisfy(hash -> assertThat(encoder.matches(PASSWORD, hash)).isTrue());
        }
    }

    private static void race(RehearsalRegistration auth, JdbcTemplate jdbc, String message,
                             Callable<ResultActions> first, Callable<ResultActions> second) throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        var executor = Executors.newFixedThreadPool(2);
        auth.raceNextWrites();
        try {
            var left = executor.submit(() -> first.call().andReturn());
            var right = executor.submit(() -> second.call().andReturn());
            List<MvcResult> results = List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
            assertThat(results).extracting(result -> result.getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
            for (MvcResult result : results) {
                var body = JSON.readTree(result.getResponse().getContentAsString());
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body).isEqualTo(JSON.valueToTree(Map.of("status", 409, "message", message, "error", message)));
                } else {
                    assertThat(body.has("password")).isFalse();
                }
            }
        } finally {
            auth.finishRace();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(auth.writerConnections).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(before + 1);
    }

    private static ResultActions register(RehearsalRegistration auth, String name, String email, String password) throws Exception {
        return register(auth.mvc, name, email, password);
    }

    private static ResultActions register(MockMvc mvc, String name, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsBytes(Map.of("username", name, "email", email, "password", password))));
    }

    private static ResultActions login(RehearsalRegistration auth, String username) throws Exception {
        return login(auth.mvc, username);
    }

    private static ResultActions login(MockMvc mvc, String username) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsBytes(Map.of("username", username, "password", PASSWORD))));
    }

    private static Flyway flyway(DataSource source, Path location, String target) {
        return Flyway.configure().dataSource(source).locations("filesystem:" + location.toString().replace('\\', '/'))
                .baselineOnMigrate(false).baselineVersion("1").cleanDisabled(true).createSchemas(false)
                .target(target).load();
    }

    private static Path copyDrafts(String name) throws IOException {
        var copy = Files.createDirectory(server.directory.resolve(name));
        try (var files = Files.list(drafts)) {
            for (Path file : files.toList()) {
                Files.copy(file, copy.resolve(file.getFileName()));
            }
        }
        return copy;
    }

    private static List<Map<String, Object>> history(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT installed_rank, version, description, type, script, checksum, success "
                + "FROM flyway_schema_history ORDER BY installed_rank");
    }

    private static void assertFailedHistory(JdbcTemplate jdbc, String version) {
        var rows = history(jdbc);
        assertThat(rows.subList(0, rows.size() - 1)).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
        assertThat(rows.get(rows.size() - 1)).containsEntry("version", version).containsEntry("success", false);
    }

    private static List<String> uniqueKeys(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT index_name FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = 'users' AND index_name IN ('uq_users_username_key','uq_users_email_key') "
                + "AND non_unique=0 AND sub_part IS NULL ORDER BY index_name", String.class);
    }

    private static int markerColumns(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                + "AND table_name='users' AND column_name='rehearsal_marker'", Integer.class);
    }

    private static Map<String, List<Map<String, Object>>> structure(JdbcTemplate jdbc) {
        return Map.of("tables", jdbc.queryForList("SELECT table_name, engine, row_format, table_collation FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name"),
                "columns", jdbc.queryForList("SELECT table_name, column_name, column_type, is_nullable, column_default, extra, collation_name "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' "
                        + "ORDER BY table_name, column_name"),
                "fk", jdbc.queryForList("""
                        SELECT k.table_name, k.column_name, k.referenced_table_name, k.referenced_column_name, r.delete_rule, r.update_rule
                        FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
                          ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name
                        WHERE k.table_schema=DATABASE() AND k.referenced_table_name IS NOT NULL ORDER BY k.table_name, k.column_name
                        """),
                "indexes", jdbc.queryForList("SELECT table_name, column_name, non_unique, seq_in_index, index_type, sub_part "
                        + "FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history' "
                        + "ORDER BY table_name,column_name,non_unique,seq_in_index"));
    }

    private static void assertTablesAndConstraints(JdbcTemplate jdbc) {
        var shape = structure(jdbc);
        assertThat(shape.get("tables")).extracting(row -> row.get("table_name")).containsExactlyInAnyOrderElementsOf(TABLES);
        assertThat(shape.get("fk")).hasSize(5);
        assertThat(uniqueKeys(jdbc)).containsExactly("uq_users_email_key", "uq_users_username_key");
        assertThat(jdbc.queryForList("SELECT is_nullable FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name='users' AND column_name IN ('username_key','email_key')", String.class)).containsExactly("NO", "NO");
        for (String insert : List.of("INSERT INTO workout_logs (user_id) VALUES (999)",
                "INSERT INTO workout_logs (exercise_id) VALUES (999)", "INSERT INTO exercise_sets (workout_log_id) VALUES (999)",
                "INSERT INTO nutrition_logs (user_id) VALUES (999)", "INSERT INTO body_weight_logs (user_id) VALUES (999)")) {
            assertThatThrownBy(() -> jdbc.update(insert)).isInstanceOf(DataIntegrityViolationException.class)
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class);
        }
    }

    private static String seed(JdbcTemplate jdbc) {
        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        jdbc.update("INSERT INTO users (id, username, email, password) VALUES (17,'Alice','alice@example.test',?)", hash);
        jdbc.update("INSERT INTO exercises (id, name) VALUES (21,'Row')");
        jdbc.update("INSERT INTO workout_logs (id,user_id,exercise_id,workout_date) VALUES (31,17,21,'2026-01-02')");
        jdbc.update("INSERT INTO exercise_sets (id,workout_log_id,set_number,weight,reps) VALUES (41,31,1,23.5,8)");
        jdbc.update("INSERT INTO nutrition_logs (id,user_id,log_date,calories,protein,carbs,fat) VALUES (51,17,'2026-01-02',2200,135,250,65)");
        jdbc.update("INSERT INTO body_weight_logs (id,user_id,log_date,weight) VALUES (61,17,'2026-01-02',60.25)");
        return hash;
    }

    private record BackfillRow(long id, byte[] username, byte[] email) { }

    private static void backfill(JdbcTemplate jdbc) {
        var rows = jdbc.query("SELECT id,username,email FROM users", (row, number) ->
                new BackfillRow(row.getLong(1), usernameKey(row.getString(2)), emailKey(row.getString(3))));
        var names = new HashSet<ByteBuffer>();
        var emails = new HashSet<ByteBuffer>();
        for (var row : rows) {
            if (!names.add(ByteBuffer.wrap(row.username())) || !emails.add(ByteBuffer.wrap(row.email()))) {
                throw new IllegalStateException("Synthetic backfill rejected colliding keys before writing");
            }
        }
        var writer = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        writer.executeWithoutResult(transaction -> jdbc.batchUpdate("UPDATE users SET username_key=?,email_key=? WHERE id=?",
                rows.stream().map(row -> new Object[]{row.username(), row.email(), row.id()}).toList()));
    }

    private static Map<String, Long> preflight(DataSource source, String filename) throws Exception {
        var metrics = new HashMap<String, Long>();
        // These checked-in reports contain neither semicolons in SQL literals nor procedure delimiters.
        String report = Files.readString(REVIEW.resolve(filename)).replaceAll("(?m)^\\s*--[^\\r\\n]*", "");
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            for (String sql : report.split(";")) {
                if (!sql.isBlank() && statement.execute(sql)) {
                    try (var rows = statement.getResultSet()) {
                        if ("metric".equals(rows.getMetaData().getColumnLabel(1))) {
                            while (rows.next()) {
                                metrics.put(rows.getString("metric"), rows.getLong("affected_rows"));
                            }
                        }
                    }
                }
            }
        }
        return metrics;
    }

    private static Map<String, List<Map<String, Object>>> snapshot(JdbcTemplate jdbc, boolean keys) {
        var backup = new HashMap<String, List<Map<String, Object>>>();
        for (String table : TABLES) {
            String columns = table.equals("users") ? "id, username, email, password" + (keys ? ", username_key, email_key" : "") : "*";
            backup.put(table, jdbc.queryForList("SELECT " + columns + " FROM " + table + " ORDER BY id"));
        }
        return backup;
    }

    private static void restore(JdbcTemplate jdbc, Map<String, List<Map<String, Object>>> backup) {
        for (String table : TABLES) {
            for (Map<String, Object> row : backup.get(table)) {
                var columns = new ArrayList<>(row.keySet());
                assertThat(columns).allMatch(column -> column.matches("[a-z_]+"));
                var placeholders = Collections.nCopies(columns.size(), "?");
                jdbc.update("INSERT INTO " + table + " (" + String.join(",", columns) + ") VALUES ("
                        + String.join(",", placeholders) + ")", columns.stream().map(row::get).toArray());
            }
        }
    }
}
