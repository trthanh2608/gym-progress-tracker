package com.gymtracker.mysqlrehearsal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IdentityCompatibilityRehearsal {
    private static final String COLLATION = "utf8mb4_0900_ai_ci";
    static final String PASSWORD = "Synthetic legacy credentials!";
    private static final String HASH = new BCryptPasswordEncoder().encode(PASSWORD);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String INSERT = "INSERT INTO users (username, email, password) VALUES (?, ?, ?)";
    private static final List<String> TRACKING = List.of("exercises", "workout_logs", "exercise_sets", "nutrition_logs", "body_weight_logs");
    private static final List<LegacyAccount> ACCOUNTS = List.of(
            new LegacyAccount(17, "Alice", "ALICE@EXAMPLE.TEST", List.of("Alice", "alice", "ALICE", " \tAlice\u2003 ")),
            new LegacyAccount(18, "Café", "café@example.test", List.of("Café", "CAFE", "CAFÉ", "Cafe\u0301", "cafe")),
            new LegacyAccount(19, "Straße", "street@example.test", List.of("Straße", "STRASSE", "Straẞe")),
            new LegacyAccount(20, "ia", "ia@example.test", List.of("ia", "IA", "\u0131a", "\u0130a")),
            new LegacyAccount(21, "Ångström", "unit@example.test", List.of("Ångström", "A\u030angstro\u0308m")));
    private static VerifiedMysql server;

    @BeforeAll
    static void verifyLauncher() throws IOException {
        server = new VerifiedMysql();
    }

    @Test
    void observesActualHibernateLoginSqlAndCollations() throws Exception {
        var source = fixture("identity_current");
        var jdbc = new JdbcTemplate(source);
        assertFixtureCollations(jdbc);
        try (var auth = new LegacyJpaAuth(source)) {
            assertLegacyLogins(auth.mvc);
            assertThat(auth.users().findByUsernameIgnoreCase("Alice ")).isEmpty();
            assertThat(auth.users().findByUsernameIgnoreCase(" Alice")).isEmpty();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username = ?", Integer.class, "\u0131a")).isZero();
            assertThat(auth.users().findByUsernameIgnoreCase("\u0131a")).hasValueSatisfying(user ->
                    assertThat(user.getId()).isEqualTo(20L));
            assertThat(auth.users().existsByEmailIgnoreCase("\u0131a@example.test")).isTrue();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, "\u0131a@example.test")).isZero();
            String loginSql = auth.statements.stream().filter(sql -> sql.contains("where upper(") && sql.contains(".username"))
                    .findFirst().orElseThrow();
            assertThat(loginSql).matches("(?is)select .* from users .* where upper\\(\\w+\\.username\\)\\s*=\\s*upper\\(\\?\\)");
            String emailSql = auth.statements.stream().filter(sql -> sql.contains("where upper(") && sql.contains(".email)"))
                    .findFirst().orElseThrow();
            assertThat(emailSql).matches("(?is)select .* from users .* where upper\\(\\w+\\.email\\)\\s*=\\s*upper\\(\\?\\).*");
            System.out.println("Observed Hibernate login SQL: " + loginSql);
            System.out.println("Observed Hibernate email lookup SQL: " + emailSql);

            var request = post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(JSON.writeValueAsBytes(Map.of("username", "  Trimmed  ",
                            "email", "  MIXED@EXAMPLE.TEST  ", "password", PASSWORD)));
            auth.mvc.perform(request).andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("Trimmed"))
                    .andExpect(jsonPath("$.email").value("mixed@example.test")).andExpect(jsonPath("$.password").doesNotExist());
        }
    }

    @ParameterizedTest
    @EnumSource(Strategy.class)
    void appliesCandidateToLegacyRowsAndTestsDatabaseUniqueness(Strategy strategy) throws Exception {
        var source = fixture(strategy.fixtureName());
        var jdbc = new JdbcTemplate(source);
        assertFixtureCollations(jdbc);
        var before = snapshot(jdbc);
        try (var auth = new LegacyJpaAuth(source)) {
            assertLegacyLogins(auth.mvc);
        }

        jdbc.execute(strategy.ddl());
        assertThat(uniqueIndexNames(jdbc)).containsExactlyInAnyOrder(strategy.index("username"), strategy.index("email"));
        assertThat(snapshot(jdbc)).isEqualTo(before);
        try (var auth = new LegacyJpaAuth(source)) {
            assertLegacyLogins(auth.mvc);
            assertThat(auth.users().existsByEmailIgnoreCase("CAFE@example.test")).isTrue();
            assertThat(auth.users().existsByEmailIgnoreCase("cafe\u0301@example.test")).isTrue();
        }

        for (String variant : List.of("Café", "CAFE", "Cafe\u0301", "STRASSE")) {
            assertDuplicate(assertThrows(DataAccessException.class, () -> jdbc.update(INSERT, variant, "unused@example.test", HASH)),
                    strategy.index("username"));
        }
        for (String variant : List.of("café@example.test", "CAFE@example.test", "cafe\u0301@example.test")) {
            assertDuplicate(assertThrows(DataAccessException.class, () -> jdbc.update(INSERT, "Unused", variant, HASH)),
                    strategy.index("email"));
        }
        assertThat(snapshot(jdbc)).isEqualTo(before);

        assertRace(source, new NewAccount("Winner", "winner-a@example.test"),
                new NewAccount("WINNER", "winner-b@example.test"), strategy.index("username"));
        assertRace(source, new NewAccount("SecondA", "shared@example.test"),
                new NewAccount("SecondB", "SHARED@example.test"), strategy.index("email"));
        assertRace(source, new NewAccount("r-ia", "dot-a@example.test"),
                new NewAccount("r-\u0131a", "dot-b@example.test"), strategy == Strategy.DIRECT ? null : strategy.index("username"));
        assertRace(source, new NewAccount("EmailA", "r-ia@example.test"),
                new NewAccount("EmailB", "r-\u0131a@example.test"), strategy == Strategy.DIRECT ? null : strategy.index("email"));

        int expectedMatches = strategy == Strategy.DIRECT ? 2 : 1;
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE UPPER(email) = UPPER(?)", Integer.class,
                "r-ia@example.test")).isEqualTo(expectedMatches);
        try (var auth = new LegacyJpaAuth(source)) {
            if (strategy == Strategy.DIRECT) {
                assertThatThrownBy(() -> auth.users().findByUsernameIgnoreCase("r-ia"))
                        .isInstanceOf(IncorrectResultSizeDataAccessException.class);
            } else {
                long keyId = jdbc.queryForObject("SELECT id FROM users WHERE username_identity = UPPER(?)", Long.class, "r-ia");
                login(auth, "r-ia").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(keyId));
                login(auth, "r-\u0131a").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(keyId));
                assertThat(jdbc.queryForMap("EXPLAIN SELECT id FROM users WHERE username_identity = UPPER(?)", "r-ia"))
                        .containsEntry("key", strategy.index("username"));
            }
        }
        var legacyPlan = jdbc.queryForMap("EXPLAIN SELECT id,email,password,username FROM users WHERE UPPER(username) = UPPER(?)", "r-ia");
        System.out.println(strategy + " legacy expression plan: type=" + legacyPlan.get("type") + ", key=" + legacyPlan.get("key"));
    }

    @ParameterizedTest
    @CsvSource({"DIRECT,username", "DIRECT,email", "GENERATED,username", "GENERATED,email"})
    void duplicateLegacyRowsRejectAlterWithoutChangingData(Strategy strategy, String field) throws IOException {
        var source = fixture(strategy.fixtureName() + (field.equals("username") ? "_user" : "_email"));
        var jdbc = new JdbcTemplate(source);
        assertFixtureCollations(jdbc);
        String username = "Unused";
        String email = "unused@example.test";
        if (field.equals("username")) {
            username = strategy == Strategy.DIRECT ? "Cafe\u0301" : "\u0131a";
        } else {
            email = strategy == Strategy.DIRECT ? "CAFE@example.test" : "\u0131a@example.test";
        }
        jdbc.update(INSERT, username, email, HASH);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE UPPER(" + field + ") = UPPER(?)", Integer.class,
                field.equals("username") ? username : email)).isEqualTo(2);
        var before = snapshot(jdbc);
        assertDuplicate(assertThrows(DataAccessException.class, () -> jdbc.execute(strategy.ddl())), strategy.index(field));
        assertThat(snapshot(jdbc)).isEqualTo(before);
        assertThat(uniqueIndexNames(jdbc)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                + "AND table_name='users' AND column_name IN ('username_identity','email_identity')", Integer.class)).isZero();
    }

    private static DataSource fixture(String name) {
        var source = server.dataSource(name);
        new ResourceDatabasePopulator(new ClassPathResource("mysql-rehearsal/legacy.sql")).execute(source);
        seedLegacyAccounts(new JdbcTemplate(source));
        return source;
    }

    static void seedLegacyAccounts(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO exercises (id, name) VALUES (7, 'Row')");
        for (LegacyAccount account : ACCOUNTS) {
            int id = account.id();
            jdbc.update("INSERT INTO users (id, username, email, password) VALUES (?, ?, ?, ?)",
                    id, account.username(), account.email(), HASH);
            jdbc.update("INSERT INTO workout_logs (id, user_id, exercise_id, workout_date) VALUES (?, ?, 7, '2026-01-02')", id, id);
            jdbc.update("INSERT INTO exercise_sets (id, workout_log_id, set_number, weight, reps) VALUES (?, ?, 1, 23.5, 8)", id, id);
            jdbc.update("INSERT INTO nutrition_logs (id, user_id, log_date, calories, protein, carbs, fat) "
                    + "VALUES (?, ?, '2026-01-02', 2200, 130, 250, 65)", id, id);
            jdbc.update("INSERT INTO body_weight_logs (id, user_id, log_date, weight) VALUES (?, ?, '2026-01-02', 60.25)", id, id);
        }
    }

    static void assertFixtureCollations(JdbcTemplate jdbc) {
        for (String column : List.of("username", "email")) {
            assertThat(jdbc.queryForMap("SELECT character_set_name, collation_name FROM information_schema.columns "
                    + "WHERE table_schema=DATABASE() AND table_name='users' AND column_name=?", column))
                    .containsEntry("character_set_name", "utf8mb4").containsEntry("collation_name", COLLATION);
        }
        assertThat(jdbc.queryForMap("SELECT @@character_set_connection AS charset, @@collation_connection AS collation, "
                + "COLLATION(UPPER(?)) AS parameter_collation", "ia"))
                .containsEntry("charset", "utf8mb4").containsEntry("collation", COLLATION).containsEntry("parameter_collation", COLLATION);
        assertThat(jdbc.queryForObject("SELECT pad_attribute FROM information_schema.collations WHERE collation_name=?",
                String.class, COLLATION)).isEqualTo("NO PAD");
    }

    static void assertLegacyLogins(MockMvc mvc) throws Exception {
        for (LegacyAccount account : ACCOUNTS) {
            for (String alias : account.aliases()) {
                login(mvc, alias).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(account.id()))
                        .andExpect(jsonPath("$.username").value(account.username())).andExpect(jsonPath("$.password").doesNotExist());
            }
        }
        login(mvc, "Alice\u00a0").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));
    }

    private static ResultActions login(LegacyJpaAuth auth, String username) throws Exception {
        return login(auth.mvc, username);
    }

    private static ResultActions login(MockMvc mvc, String username) throws Exception {
        return mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsBytes(Map.of("username", username, "password", PASSWORD))));
    }

    private static void assertRace(DataSource source, NewAccount first, NewAccount second, String losingIndex) throws Exception {
        var jdbc = new JdbcTemplate(source);
        var writer = new TransactionTemplate(new DataSourceTransactionManager(source));
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        var gate = new CyclicBarrier(2);
        Set<Long> connections = ConcurrentHashMap.newKeySet();
        var workers = Executors.newFixedThreadPool(2);
        try {
            var left = workers.submit(() -> compete(writer, jdbc, gate, connections, first));
            var right = workers.submit(() -> compete(writer, jdbc, gate, connections, second));
            var results = List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
            var failures = results.stream().flatMap(Optional::stream).toList();
            assertThat(connections).hasSize(2);
            if (losingIndex == null) {
                assertThat(failures).isEmpty();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(before + 2);
            } else {
                assertThat(failures).hasSize(1);
                assertDuplicate(failures.get(0), losingIndex);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(before + 1);
            }
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static Optional<DataAccessException> compete(TransactionTemplate writer, JdbcTemplate jdbc, CyclicBarrier gate,
            Set<Long> connections, NewAccount account) {
        try {
            writer.executeWithoutResult(transaction -> {
                connections.add(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
                assertThat(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM users WHERE UPPER(username) = UPPER(?) "
                        + "OR UPPER(email) = UPPER(?))", Boolean.class, account.username(), account.email())).isFalse();
                try {
                    gate.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Concurrent insert interrupted", failure);
                } catch (BrokenBarrierException | TimeoutException failure) {
                    throw new IllegalStateException("Both independent connections must be ready", failure);
                }
                jdbc.update(INSERT, account.username(), account.email(), HASH);
            });
            return Optional.empty();
        } catch (DataAccessException failure) {
            return Optional.of(failure);
        }
    }

    private static void assertDuplicate(DataAccessException failure, String index) {
        var cause = NestedExceptionUtils.getMostSpecificCause(failure);
        assertThat(cause).isInstanceOfSatisfying(SQLException.class, sql -> {
            assertThat(sql.getErrorCode()).isEqualTo(1062);
            assertThat(sql.getSQLState()).isEqualTo("23000");
            assertThat(sql.getMessage()).contains(index);
        });
    }

    private static List<String> uniqueIndexNames(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT index_name FROM information_schema.statistics WHERE table_schema=DATABASE() "
                + "AND table_name='users' AND index_name <> 'PRIMARY' AND non_unique=0 AND sub_part IS NULL", String.class);
    }

    private static Map<String, List<Map<String, Object>>> snapshot(JdbcTemplate jdbc) {
        var rows = new LinkedHashMap<String, List<Map<String, Object>>>();
        rows.put("users", jdbc.queryForList("SELECT id, username, email, password FROM users ORDER BY id"));
        for (String table : TRACKING) {
            rows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        return rows;
    }

    private record LegacyAccount(int id, String username, String email, List<String> aliases) { }

    private record NewAccount(String username, String email) { }

    private enum Strategy {
        DIRECT("identity-alternatives/A__direct_display_uniqueness.sql.draft", "direct"),
        GENERATED("strategy-b/V2__enforce_legacy_account_uniqueness.sql", "identity");

        private final String filename;
        private final String suffix;

        Strategy(String filename, String suffix) {
            this.filename = filename;
            this.suffix = suffix;
        }

        String ddl() throws IOException {
            return Files.readString(Path.of("migration-review", filename));
        }

        String index(String field) {
            return "uq_users_" + field + "_" + suffix;
        }

        String fixtureName() {
            return "identity_" + name().toLowerCase(Locale.ROOT);
        }
    }
}
