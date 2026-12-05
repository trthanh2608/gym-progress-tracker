package com.gymtracker.mysqlrehearsal;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.assertGeneratedIndexes;
import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.legacySchema;
import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.stageMigrations;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.PASSWORD;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.seedLegacyAccounts;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.flyway;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.history;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.snapshot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StrategyBUpgradeRehearsal {
    private static final int ADDITIONAL_USERS = 2_000;
    private static final int TOTAL_USERS = ADDITIONAL_USERS + 5;
    private static final String BLOCKED_DDL = """
            SELECT COUNT(*) FROM information_schema.processlist WHERE DB=DATABASE()
            AND STATE='Waiting for table metadata lock' AND REGEXP_LIKE(INFO,'ALTER[[:space:]]+TABLE[[:space:]]+users','i')
            """;

    @Test
    void rejectsUnverifiedTargetsAndRunsReadOnlyPreflightOnIncompatibleSyntheticRows() throws Exception {
        var mysql = new VerifiedMysql();
        assertThatThrownBy(() -> mysql.dataSource("gym_tracker")).isInstanceOf(IllegalArgumentException.class);
        var missingIdentity = new HashMap<>(System.getenv());
        missingIdentity.remove("GYM_REHEARSAL_MARKER");
        assertThatThrownBy(() -> new VerifiedMysql(missingIdentity)).isInstanceOf(IllegalStateException.class);
        missingIdentity.put("GYM_REHEARSAL_MARKER", "migration_it_" + "0".repeat(32));
        assertThatThrownBy(() -> new VerifiedMysql(missingIdentity).dataSource("upgrade_preflight").getConnection())
                .isInstanceOf(SQLException.class).hasMessageContaining("isolated MySQL identity");

        var source = legacySchema(mysql, "upgrade_preflight");
        try (var connection = source.getConnection()) {
            assertThatThrownBy(() -> connection.setCatalog("gym_tracker"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("verified fixture schema");
        }
        var jdbc = new JdbcTemplate(source);
        seedLegacyAccounts(jdbc);
        UpgradePreflight.inspect(source).requireCleanLegacy();

        jdbc.update("UPDATE users SET password = ? WHERE id = ?", "synthetic-unknown-format", 17);
        var beforeCredentialCheck = snapshot(jdbc, false);
        var credentialOnly = UpgradePreflight.inspect(source);
        assertThat(credentialOnly.findings()).containsExactlyEntriesOf(
                Map.of("users.credential_missing_or_invalid_shape", 1L));
        assertThatThrownBy(credentialOnly::requireCleanLegacy).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Read-only preflight blocked upgrade");
        assertThat(snapshot(jdbc, false)).isEqualTo(beforeCredentialCheck);

        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        jdbc.update("INSERT INTO users (username,email,password) VALUES (?,?,?)", "\u0131a", "\u0131a@example.test", hash);
        jdbc.update("INSERT INTO users (username,email,password) VALUES (NULL,NULL,?)", hash);
        jdbc.update("INSERT INTO users (username,email,password) VALUES ('   ','invalid-email',?)", hash);
        jdbc.update("INSERT INTO workout_logs (user_id, exercise_id, workout_date) VALUES (NULL,7,'2026-01-02')");
        jdbc.update("INSERT INTO body_weight_logs (user_id,log_date,weight) VALUES (17,'2026-01-02',0)");
        jdbc.update("INSERT INTO exercise_sets (workout_log_id,set_number,weight,reps) VALUES (17,1,20,0)");
        // Reproduce schema drift with an orphan only in this fixture. A real orphan is a preflight stop.
        jdbc.execute("ALTER TABLE nutrition_logs DROP FOREIGN KEY nutrition_logs_ibfk_1");
        jdbc.update("INSERT INTO nutrition_logs (user_id,log_date,calories,protein,carbs,fat) "
                + "VALUES (999999,'2026-01-02',1,1,1,1)");

        var before = snapshot(jdbc, false);
        var report = UpgradePreflight.inspect(source);
        assertThat(report.counts()).containsEntry("username.old_lookup.groups", 1L)
                .containsEntry("email.old_lookup.groups", 1L).containsEntry("users.username_null", 1L)
                .containsEntry("users.email_null", 1L).containsEntry("users.username_missing_or_invalid", 2L)
                .containsEntry("users.email_missing_or_suspect", 2L).containsEntry("workout_logs.user.missing", 1L)
                .containsEntry("nutrition_logs.user.dangling", 1L).containsEntry("body_weight_logs.date_or_weight_invalid", 1L)
                .containsEntry("exercise_sets.measurement_missing_or_invalid", 1L);
        assertThat(report.foreignKeyParts()).isEqualTo(4);
        assertThatThrownBy(report::requireCleanLegacy).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Read-only preflight blocked upgrade");
        assertThat(snapshot(jdbc, false)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
                + "AND table_name='flyway_schema_history'", Integer.class)).isZero();
        System.out.println("Upgrade dirty preflight counts: " + report.findings());
    }

    @Test
    @Timeout(45)
    void measuresTheApprovedMigrationWithAndWithoutAnHeldMetadataLock() throws Exception {
        var mysql = new VerifiedMysql();
        var staged = stageMigrations(mysql);
        var idle = mysql.dataSource("upgrade_idle");
        var busy = mysql.dataSource("upgrade_busy");

        long setup = System.nanoTime();
        prepareLoad(idle, staged);
        long idleSetup = elapsedMillis(setup);
        prepareLoad(busy, staged);

        var withoutContention = runV2(idle, staged);
        withContention(busy, staged, withoutContention, idleSetup);
        verifyMigrated(idle, staged, TOTAL_USERS);
        verifyMigrated(busy, staged, TOTAL_USERS + 1);
    }

    private static void prepareLoad(DataSource source, Path staged) {
        assertThat(flyway(source, staged, "1").migrate().migrationsExecuted).isEqualTo(1);
        var jdbc = new JdbcTemplate(source);
        seedLegacyAccounts(jdbc);
        var rows = new ArrayList<Object[]>();
        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        for (int index = 0; index < ADDITIONAL_USERS; index++) {
            rows.add(new Object[]{"synthetic-" + index, "synthetic-" + index + "@example.test", hash});
        }
        jdbc.batchUpdate("INSERT INTO users (username,email,password) VALUES (?,?,?)", rows);
        var preflight = UpgradePreflight.inspect(source);
        preflight.requireCleanLegacy();
        assertThat(preflight.tables()).isEqualTo(7); // Six application tables and Flyway history.
        assertThat(preflight.foreignKeyParts()).isEqualTo(5);
        assertThat(preflight.environment()).containsEntry("default_character_set_name", "utf8mb4")
                .containsEntry("connection_charset", "utf8mb4").containsEntry("username_collation", "utf8mb4_0900_ai_ci")
                .containsEntry("username_padding", "NO PAD").containsEntry("email_collation", "utf8mb4_0900_ai_ci")
                .containsEntry("connection_collation", "utf8mb4_0900_ai_ci");
        System.out.println("Upgrade clean preflight: " + preflight.environment() + ", tables=" + preflight.tables()
                + ", columns=" + preflight.columns() + ", index parts=" + preflight.indexParts()
                + ", foreign keys=" + preflight.foreignKeyParts() + ", findings=" + preflight.findings());
    }

    private static void withContention(DataSource source, Path staged, Timing idle, long idleSetup) throws Exception {
        var workers = Executors.newFixedThreadPool(3);
        try (var holding = source.getConnection(); var observer = source.getConnection();
             var reader = source.getConnection(); var writer = source.getConnection()) {
            for (Connection session : new Connection[]{holding, observer, reader, writer}) {
                try (var statement = session.createStatement()) {
                    statement.execute("SET SESSION lock_wait_timeout=8");
                }
            }
            long readerId = scalar(reader, "SELECT CONNECTION_ID()");
            long writerId = scalar(writer, "SELECT CONNECTION_ID()");
            holding.setAutoCommit(false);
            assertThat(scalar(holding, "SELECT COUNT(*) FROM users")).isEqualTo(TOTAL_USERS);
            long holdStart = System.nanoTime();
            Future<Timing> ddl = workers.submit(() -> runV2(source, staged));
            try {
                awaitDdlWait(observer);
                long observedWait = elapsedMillis(holdStart);
                Future<ReadTiming> read = workers.submit(() -> {
                    long start = System.nanoTime();
                    return new ReadTiming(scalar(reader, "SELECT COUNT(*) FROM users"), elapsedMillis(start));
                });
                Future<Long> write = workers.submit(() -> {
                    long start = System.nanoTime();
                    try (var statement = writer.prepareStatement("INSERT INTO users(username,email,password) "
                            + "SELECT 'lock-probe-user','lock-probe@example.test',password FROM users WHERE id=17")) {
                        assertThat(statement.executeUpdate()).isEqualTo(1);
                    }
                    return elapsedMillis(start);
                });
                // Keep the already observed lock held for a bounded window while the new requests arrive.
                Thread.sleep(Duration.ofMillis(300).toMillis());
                boolean readWaiting = waiting(observer, readerId);
                boolean writeWaiting = waiting(observer, writerId);
                long held = elapsedMillis(holdStart);
                holding.commit();

                Timing busy = ddl.get(12, TimeUnit.SECONDS);
                ReadTiming completedRead = read.get(12, TimeUnit.SECONDS);
                assertThat(completedRead.rows()).isBetween((long) TOTAL_USERS, (long) TOTAL_USERS + 1);
                long writeMillis = write.get(12, TimeUnit.SECONDS);
                System.out.printf(Locale.ROOT, "Upgrade timing ms: users=%d, V1+seed+preflight=%d, idle-flyway=%d, idle-V2-alter=%d, "
                                + "held-reader=%d, first-MDL-observation=%d, busy-flyway=%d, busy-V2-alter=%d, "
                                + "concurrent-read=%d (MDL-wait=%s), concurrent-write=%d (MDL-wait=%s)%n",
                        TOTAL_USERS, idleSetup, idle.totalMillis(), idle.alterMillis(), held, observedWait,
                        busy.totalMillis(), busy.alterMillis(), completedRead.millis(), readWaiting, writeMillis, writeWaiting);
            } finally {
                holding.rollback();
            }
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static void awaitDdlWait(Connection observer) throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            if (scalar(observer, BLOCKED_DDL) == 1) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("ALTER did not report a bounded MySQL metadata lock wait");
    }

    private static boolean waiting(Connection observer, long id) throws SQLException {
        try (var query = observer.prepareStatement("SELECT COUNT(*) FROM information_schema.processlist "
                + "WHERE DB=DATABASE() AND ID=? AND STATE='Waiting for table metadata lock'")) {
            query.setLong(1, id);
            try (var rows = query.executeQuery()) {
                return rows.next() && rows.getInt(1) == 1;
            }
        }
    }

    private static long scalar(Connection session, String sql) throws SQLException {
        try (var statement = session.createStatement(); var rows = statement.executeQuery(sql)) {
            if (!rows.next()) {
                throw new SQLException("Expected a result from the isolated observation query");
            }
            return rows.getLong(1);
        }
    }

    private static Timing runV2(DataSource source, Path staged) {
        var target = Flyway.configure().configuration(flyway(source, staged, "2").getConfiguration())
                .initSql("SET SESSION lock_wait_timeout=8").lockRetryCount(1).load();
        long start = System.nanoTime();
        MigrateResult result = target.migrate();
        long wallMillis = elapsedMillis(start);
        assertThat(result.migrationsExecuted).isEqualTo(1);
        var step = result.migrations.get(0);
        assertThat(step.version).isEqualTo("2");
        return new Timing(wallMillis, step.executionTime);
    }

    private static void verifyMigrated(DataSource source, Path staged, int rows) {
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(rows);
        assertGeneratedIndexes(jdbc);
        assertThat(history(jdbc)).extracting(step -> step.get("version")).containsExactly("1", "2");
        var postflight = UpgradePreflight.inspect(source);
        assertThat(postflight.generatedColumns()).isEqualTo(2);
        assertThat(postflight.accountIndexes()).isEqualTo(2);
        var target = flyway(source, staged, "2");
        target.validate();
        assertThat(target.migrate().migrationsExecuted).isZero();
    }

    private static long elapsedMillis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private record Timing(long totalMillis, int alterMillis) { }

    private record ReadTiming(long rows, long millis) { }
}
