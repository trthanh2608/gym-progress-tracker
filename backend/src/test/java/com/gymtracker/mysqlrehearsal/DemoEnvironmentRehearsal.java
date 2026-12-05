package com.gymtracker.mysqlrehearsal;

import com.gymtracker.GymTrackerApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HexFormat;

import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.flyway;
import static com.gymtracker.mysqlrehearsal.MysqlFlywayRehearsal.history;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Only invoked by the disposable demo launcher. Flyway is a test dependency. */
class DemoEnvironmentRehearsal {
    private static final String V1 = "V1__legacy_schema.sql";
    private static final String V2 = "V2__enforce_legacy_account_uniqueness.sql";

    @Test
    void emptyDemoMigrationsAndSeedAreExplicitAndStartupValidatesTheResult() throws Exception {
        Path datadir = Path.of(required("DATADIR", ".+")).toRealPath();
        Path target = Path.of("target").toRealPath();
        assertThat(datadir.getParent().getParent()).isEqualTo(target);
        assertThat(datadir.getFileName().toString()).isEqualTo("data");
        assertThat(datadir.getParent().getFileName().toString()).startsWith("mysql-demo-");
        Path staged = Files.createDirectory(datadir.getParent().resolve("migrations"));
        stage(staged.resolve(V1), Path.of("migration-review/drafts/" + V1 + ".draft"),
                "24f311bc146346b0e3190ccbcf7a6ca8a667bb00a52b1bba5fe1d272a3a21310");
        stage(staged.resolve(V2), Path.of("migration-review/strategy-b/" + V2),
                "078de924886feecff9aa44de924f66c4e1e64954213c554a3abf8b594287898d");

        DataSource source = migrator(datadir);
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()
                """, Integer.class)).isZero();
        assertThat(flyway(source, staged, "1").migrate().migrationsExecuted).isEqualTo(1);
        assertThatThrownBy(() -> demo().run())
                .hasRootCauseMessage("Demo schema is missing the approved Strategy B unique indexes.");
        assertThat(history(jdbc)).extracting(row -> row.get("version")).containsExactly("1");
        assertThat(flyway(source, staged, "2").migrate().migrationsExecuted).isEqualTo(1);
        flyway(source, staged, "2").validate();
        var migrations = history(jdbc);
        assertThat(migrations).extracting(row -> row.get("script")).containsExactly(V1, V2);
        assertThat(migrations).allSatisfy(row -> assertThat(row)
                .containsEntry("type", "SQL").containsEntry("success", true).hasEntrySatisfying("checksum",
                        checksum -> assertThat(checksum).isInstanceOf(Number.class)));
        assertThat(flyway(source, staged, "2").migrate().migrationsExecuted).isZero();

        String seed = Files.readString(Path.of("demo/exercises.sql"));
        assertThat(jdbc.update(seed)).isEqualTo(9);
        var catalog = jdbc.queryForList("SELECT id, name, muscle_group FROM exercises ORDER BY id");
        assertThat(jdbc.update(seed)).isZero();
        assertThat(jdbc.queryForList("SELECT id, name, muscle_group FROM exercises ORDER BY id")).isEqualTo(catalog);
        for (String table : new String[]{"users", "workout_logs", "exercise_sets", "nutrition_logs", "body_weight_logs"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).isZero();
        }

        assertThatThrownBy(() -> demo().run("--GYM_DEMO_DB_UUID=00000000-0000-0000-0000-000000000000"))
                .hasRootCauseMessage("MySQL identity does not match the disposable demo target.");
        try (var application = demo().run()) {
            var env = application.getEnvironment();
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("never");
            assertThat(env.getProperty("spring.flyway.enabled")).isEqualTo("false");
            assertThat(application.getBeansOfType(Flyway.class)).isEmpty();
        }
        assertThat(history(jdbc)).isEqualTo(migrations);
        System.out.printf("Demo V1/V2 Flyway checksums: %s; catalog: 9 rows, second seed inserted 0.%n",
                migrations.stream().map(row -> row.get("checksum")).toList());
    }

    private static SpringApplicationBuilder demo() {
        return new SpringApplicationBuilder(GymTrackerApplication.class).profiles("demo")
                .properties("spring.main.banner-mode=off");
    }

    private static void stage(Path destination, Path source, String approvedHash) throws Exception {
        // Normalize line endings before fingerprinting so Git's Windows checkout settings do not affect approval.
        Files.writeString(destination, Files.readString(source).replace("\r\n", "\n"));
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(destination))))
                .isEqualTo(approvedHash);
    }

    private static DataSource migrator(Path datadir) {
        String schema = required("SCHEMA", "gym_demo_[a-f0-9]{16}");
        String user = "gym_demo_mig_" + schema.substring("gym_demo_".length());
        String uuid = required("UUID", "[0-9a-fA-F-]{36}");
        String marker = required("MARKER", "migration_it_[0-9a-f]{32}");
        int port = Integer.parseInt(required("PORT", "[0-9]{4,5}"));
        assertThat(port).isBetween(1024, 65535).isNotEqualTo(3306);
        String url = "jdbc:mysql://127.0.0.1:" + port + "/" + schema
                + "?sslMode=REQUIRED&allowLoadLocalInfile=false&connectTimeout=3000";
        return new DriverManagerDataSource(url, user, required("MIGRATION_PASSWORD", "[0-9a-f]{32}")) {
            @Override
            protected Connection getConnectionFromDriver(java.util.Properties properties) throws SQLException {
                Connection connection = super.getConnectionFromDriver(properties);
                try {
                    try (var statement = connection.createStatement(); var row = statement.executeQuery("""
                            SELECT DATABASE(), CURRENT_USER(), @@server_uuid, @@datadir, @@bind_address, @@port,
                                   @@shared_memory_base_name, VERSION()
                            """)) {
                        if (!row.next() || !schema.equals(row.getString(1))
                                || !(user + "@127.0.0.1").equals(row.getString(2)) || !uuid.equalsIgnoreCase(row.getString(3))
                                || !datadir.equals(Path.of(row.getString(4)).toRealPath())
                                || !"127.0.0.1".equals(row.getString(5)) || port != row.getInt(6)
                                || !marker.equals(row.getString(7)) || !row.getString(8).startsWith("8.0.")) {
                            throw new SQLException("Migration connection failed the disposable server identity check.");
                        }
                    }
                    return connection;
                } catch (SQLException | IOException | RuntimeException failure) {
                    connection.close();
                    throw new SQLException("Migration connection identity could not be verified.", failure);
                }
            }
        };
    }

    private static String required(String name, String pattern) {
        String value = System.getenv("GYM_DEMO_DB_" + name);
        if (value == null || !value.matches(pattern)) throw new IllegalStateException("Use backend/demo/run_demo.py.");
        return value;
    }
}
