package com.gymtracker.mysqlrehearsal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.assertGeneratedIndexes;
import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.stageMigrations;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.flyway;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.history;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.structure;

/** One opt-in Strategy B run on the launcher's synthetic schemas. */
final class CredentialAnomalyRehearsal {
    static final String APPROVAL_VARIABLE = "GYM_REHEARSAL_CREDENTIAL_APPROVAL";
    static final String APPROVAL = "2.7.3F.4-synthetic";
    static final String CREDENTIAL_FINDING = "users.credential_missing_or_invalid_shape";
    static final String REFERENCE = "upgrade_credential_reference";
    static final String LEGACY_V1 = "upgrade_credential_baseline";
    static final String TARGET = "upgrade_credential";
    static final String BLOCKED_TARGET = "upgrade_credential_blocked";

    private static final Map<String, Long> EXPECTED_FINDINGS = Map.of(CREDENTIAL_FINDING, 1L);
    private static final Set<String> IDENTITY_COLUMNS = Set.of("username_identity", "email_identity");
    private static final List<String> TRACKING_TABLES = List.of(
            "exercises", "workout_logs", "exercise_sets", "nutrition_logs", "body_weight_logs");
    private static final List<String> TABLES = List.of(
            "body_weight_logs", "exercise_sets", "exercises", "nutrition_logs", "users", "workout_logs");
    private static final String COLLATION = "utf8mb4_0900_ai_ci";

    private final VerifiedMysql mysql;
    private final Map<String, List<Map<String, Object>>> approvedStructure;
    private final Snapshot approvedData;

    private CredentialAnomalyRehearsal(VerifiedMysql mysql) {
        this.mysql = mysql;
        var v1 = new JdbcTemplate(mysql.dataSource(LEGACY_V1));
        approvedStructure = legacyStructure(v1, false);
        var reference = mysql.dataSource(REFERENCE);
        requireLegacyTarget(reference);
        approvedData = capture(reference);
    }

    static CredentialAnomalyRehearsal approveSyntheticFixture(VerifiedMysql mysql, String approval) {
        require(APPROVAL.equals(approval) && APPROVAL.equals(System.getenv(APPROVAL_VARIABLE)),
                "Explicit approval for this synthetic credential rehearsal is required");
        return new CredentialAnomalyRehearsal(mysql);
    }

    // Kept separate from requireCleanLegacy(), which remains the default for all other paths.
    private void requireLegacyTarget(DataSource source) {
        var report = requireOnlyApprovedFinding(source);
        var jdbc = new JdbcTemplate(source);
        require(report.generatedColumns() == 0 && report.accountIndexes() == 0
                        && approvedStructure.equals(legacyStructure(jdbc, false)),
                "Legacy structure does not match the independent V1 reference");
        require(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'
                """, Long.class) == 0, "Existing migration history blocks this legacy rehearsal");
    }

    void requireReady(String fixture) {
        requireReady(target(fixture));
    }

    private void requireReady(DataSource source) {
        requireLegacyTarget(source);
        requireUnchangedData(source);
    }

    void migrateSyntheticFixture() throws IOException {
        var source = target(TARGET);
        var staged = stageMigrations(mysql);
        requireReady(source);
        flyway(source, staged, "1").baseline();
        var v2 = flyway(source, staged, "2");
        require(v2.migrate().migrationsExecuted == 1, "Expected exactly one Strategy B migration");
        v2.validate();
        verifyAfterMigration(source);
    }

    void verifyAfterMigration() {
        verifyAfterMigration(target(TARGET));
    }

    private void verifyAfterMigration(DataSource source) {
        requireUnchangedData(source);
        var report = requireOnlyApprovedFinding(source);
        var jdbc = new JdbcTemplate(source);
        require(report.generatedColumns() == 2 && report.accountIndexes() == 2
                        && approvedStructure.equals(legacyStructure(jdbc, true)),
                "Unexpected change to legacy schema or Strategy B metadata");
        require(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'users'
                  AND column_name IN ('username_identity', 'email_identity')
                """, Long.class) == 2, "Unexpected index on a Strategy B identity column");
        assertGeneratedIndexes(jdbc);
        var versions = history(jdbc);
        require(versions.size() == 2
                        && "1".equals(versions.get(0).get("version"))
                        && "BASELINE".equals(versions.get(0).get("type"))
                        && Boolean.TRUE.equals(versions.get(0).get("success"))
                        && "2".equals(versions.get(1).get("version"))
                        && "SQL".equals(versions.get(1).get("type"))
                        && versions.get(1).get("checksum") != null
                        && Boolean.TRUE.equals(versions.get(1).get("success")),
                "Unexpected migration history");
    }

    private DataSource target(String fixture) {
        require(Set.of(TARGET, BLOCKED_TARGET).contains(fixture), "Unapproved credential rehearsal schema");
        return mysql.dataSource(fixture);
    }

    private void requireUnchangedData(DataSource source) {
        var data = capture(source);
        require(approvedData.accounts.equals(data.accounts), "Account IDs, identity bytes or credential bytes differ");
        require(approvedData.tracking.equals(data.tracking), "Tracking records or ownership differ");
    }

    private static Snapshot capture(DataSource source) {
        var snapshot = new TransactionTemplate(new DataSourceTransactionManager(source));
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return snapshot.execute(status -> new Snapshot(new JdbcTemplate(source)));
    }

    private static UpgradePreflight.Report requireOnlyApprovedFinding(DataSource source) {
        var report = UpgradePreflight.inspect(source);
        require(EXPECTED_FINDINGS.equals(report.findings()), "Preflight findings differ from the one approved anomaly");
        require("8.0.46".equals(report.environment().get("server_version")), "Unexpected MySQL rehearsal version");
        for (String key : List.of("default_collation_name", "connection_collation", "username_collation", "email_collation")) {
            require(COLLATION.equals(report.environment().get(key)), "Unexpected preflight collation");
        }
        for (String key : List.of("default_character_set_name", "connection_charset", "username_charset", "email_charset")) {
            require("utf8mb4".equals(report.environment().get(key)), "Unexpected preflight character set");
        }
        require("NO PAD".equals(report.environment().get("username_padding"))
                        && "NO PAD".equals(report.environment().get("email_padding")),
                "Unexpected identity collation padding");
        return report;
    }

    private static Map<String, List<Map<String, Object>>> legacyStructure(JdbcTemplate jdbc, boolean afterV2) {
        require(TABLES.equals(jdbc.queryForList("""
                SELECT table_name FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'
                  AND index_name = 'PRIMARY' AND column_name = 'id'
                ORDER BY table_name
                """, String.class)), "Expected primary keys are missing");
        require(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'
                  AND (is_visible <> 'YES' OR collation <> 'A' OR expression IS NOT NULL
                       OR (index_name = 'PRIMARY' AND seq_in_index <> 1))
                """, Long.class) == 0, "Unexpected index definition");
        require(jdbc.queryForObject("SELECT @@SESSION.foreign_key_checks AND @@SESSION.unique_checks",
                Integer.class) == 1, "Foreign key and uniqueness checks must be active");
        require(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.key_column_usage
                WHERE table_schema = DATABASE() AND referenced_table_schema <> DATABASE()
                """, Long.class) == 0, "Foreign key refers outside the rehearsal schema");
        var shape = structure(jdbc);
        if (!afterV2) {
            return shape;
        }
        return Map.of("tables", shape.get("tables"), "fk", shape.get("fk"),
                "columns", withoutIdentityColumns(shape.get("columns")),
                "indexes", withoutIdentityColumns(shape.get("indexes")));
    }

    private static List<Map<String, Object>> withoutIdentityColumns(List<Map<String, Object>> rows) {
        return rows.stream()
                .filter(row -> !("users".equals(row.get("table_name")) && IDENTITY_COLUMNS.contains(row.get("column_name"))))
                .toList();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static final class Snapshot {
        private final List<Map<String, Object>> accounts;
        private final List<List<Map<String, Object>>> tracking;

        Snapshot(JdbcTemplate jdbc) {
            accounts = jdbc.queryForList("""
                    SELECT id, HEX(username) AS username_bytes, HEX(email) AS email_bytes,
                           HEX(password) AS credential_bytes
                    FROM users ORDER BY id
                    """);
            tracking = TRACKING_TABLES.stream()
                    .map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"))
                    .toList();
        }
    }
}
