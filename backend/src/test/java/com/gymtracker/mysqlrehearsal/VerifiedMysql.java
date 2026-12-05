package com.gymtracker.mysqlrehearsal;

import org.springframework.jdbc.datasource.AbstractDataSource;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Accepts only the launcher's isolated identity, never a caller-supplied JDBC URL. */
final class VerifiedMysql {
    private static final Set<String> FIXTURES = Set.of("fresh", "reference", "legacy", "duplicates", "missing", "partial", "restored", "accounts",
            "identity_current", "identity_direct", "identity_generated", "identity_direct_user", "identity_direct_email",
            "identity_generated_user", "identity_generated_email", "strategy_b_fresh", "strategy_b_legacy",
            "strategy_b_reference", "strategy_b_dirty", "strategy_b_drift", "strategy_b_partial", "strategy_b_restore");
    final Path directory;
    private final Path datadir;
    private final String uuid;
    private final int port;
    private final String token;
    private final String password;

    VerifiedMysql() throws IOException {
        this(System.getenv());
    }

    VerifiedMysql(Map<String, String> environment) throws IOException {
        token = requireEnv(environment, "TOKEN", "[0-9a-f]{16}");
        password = requireEnv(environment, "PASSWORD", "[0-9a-f]{32}");
        uuid = UUID.fromString(requireEnv(environment, "UUID", "[0-9a-fA-F-]{36}")).toString();
        port = Integer.parseInt(requireEnv(environment, "PORT", "[0-9]{4,5}"));
        if (port < 1024 || port > 65535 || port == 3306) {
            throw new IllegalStateException("Reserved or default MySQL port refused");
        }
        var target = Path.of("target").toAbsolutePath().normalize();
        directory = Path.of(requireEnv(environment, "DIRECTORY", ".+")).toRealPath();
        if (!target.equals(directory.getParent()) || !directory.getFileName().toString().startsWith("mysql-rehearsal-")) {
            throw new IllegalStateException("The rehearsal directory must be a private child of backend/target");
        }
        datadir = directory.resolve("data").toRealPath();
        if (!datadir.getParent().equals(directory)) {
            throw new IllegalStateException("The data directory must belong to this rehearsal");
        }
    }

    private static String requireEnv(Map<String, String> environment, String name, String pattern) {
        String value = environment.get("GYM_REHEARSAL_" + name);
        if (value == null || !value.matches(pattern)) {
            throw new IllegalStateException("Use the disposable launcher with --flyway to supply the test identity");
        }
        return value;
    }

    AbstractDataSource dataSource(String fixture) {
        if (!FIXTURES.contains(fixture)) {
            throw new IllegalArgumentException("Unknown disposable fixture");
        }
        String schema = "gym_rehearsal_" + token + "_" + fixture;
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                String url = "jdbc:mysql://127.0.0.1:" + port + "/" + schema
                        + "?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=20000";
                Connection connection = DriverManager.getConnection(url, "rehearsal_" + token, password);
                try (var command = connection.createStatement(); var rows = command.executeQuery(
                        "SELECT DATABASE(), @@server_uuid, @@datadir, @@bind_address, @@port, VERSION()")) {
                    if (rows.next() && schema.equals(rows.getString(1)) && uuid.equalsIgnoreCase(rows.getString(2))
                            && datadir.equals(Path.of(rows.getString(3)).toRealPath())
                            && "127.0.0.1".equals(rows.getString(4)) && port == rows.getInt(5)
                            && rows.getString(6).startsWith("8.0.")) {
                        return connection;
                    }
                } catch (IOException | SQLException | RuntimeException failure) {
                    connection.close();
                    throw new SQLException("Unable to prove isolated MySQL identity", failure);
                }
                connection.close();
                throw new SQLException("Connection does not match the isolated MySQL identity");
            }

            @Override
            public Connection getConnection(String user, String credential) throws SQLException {
                throw new SQLException("Caller-supplied MySQL credentials are forbidden in this rehearsal");
            }
        };
    }
}
