package com.gymtracker.mysqlrehearsal;

import org.springframework.jdbc.datasource.AbstractDataSource;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Accepts only the launcher's isolated identity, never a caller-supplied JDBC URL. */
final class VerifiedMysql {
    private static final Set<String> FIXTURES = Set.of("fresh", "reference", "legacy", "duplicates", "missing", "partial", "restored", "accounts",
            "identity_current", "identity_direct", "identity_generated", "identity_direct_user", "identity_direct_email",
            "identity_generated_user", "identity_generated_email", "strategy_b_fresh", "strategy_b_legacy",
            "strategy_b_reference", "strategy_b_dirty", "strategy_b_drift", "strategy_b_partial", "strategy_b_restore",
            "upgrade_http", "upgrade_preflight", "upgrade_idle", "upgrade_busy",
            "upgrade_credential_reference", "upgrade_credential_baseline", "upgrade_credential",
            "upgrade_credential_blocked");
    private static final Set<String> FIXTURE_PRIVILEGES = Set.of("ALTER", "CREATE", "DELETE", "INDEX", "INSERT", "REFERENCES", "SELECT", "UPDATE");
    private static final Pattern SCHEMA_GRANT = Pattern.compile("GRANT ([A-Z, ]+) ON `([^`]+)`\\.\\* TO (.+)");
    final Path directory;
    private final Path datadir;
    private final String uuid;
    private final int port;
    private final String token;
    private final String password;
    private final String marker;

    VerifiedMysql() throws IOException {
        this(System.getenv());
    }

    VerifiedMysql(Map<String, String> environment) throws IOException {
        token = requireEnv(environment, "TOKEN", "[0-9a-f]{16}");
        password = requireEnv(environment, "PASSWORD", "[0-9a-f]{32}");
        uuid = UUID.fromString(requireEnv(environment, "UUID", "[0-9a-fA-F-]{36}")).toString();
        marker = requireEnv(environment, "MARKER", "migration_it_[0-9a-f]{32}");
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
        String schema = schemaName(fixture);
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                String url = "jdbc:mysql://127.0.0.1:" + port + "/" + schema
                        + "?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=20000";
                Connection connection = DriverManager.getConnection(url, "rehearsal_" + token, password);
                try {
                    verify(connection, schema);
                    return guardConnection(connection, schema);
                } catch (SQLException | RuntimeException failure) {
                    try {
                        connection.close();
                    } catch (SQLException closingFailure) {
                        failure.addSuppressed(closingFailure);
                    }
                    throw failure;
                }
            }

            @Override
            public Connection getConnection(String user, String credential) throws SQLException {
                throw new SQLException("Caller-supplied MySQL credentials are forbidden in this rehearsal");
            }
        };
    }

    private String schemaName(String fixture) {
        return "gym_rehearsal_" + token + "_" + fixture;
    }

    private void verify(Connection connection, String schema) throws SQLException {
        try (var command = connection.createStatement()) {
            try (var rows = command.executeQuery("""
                    SELECT DATABASE(), @@server_uuid, @@datadir, @@bind_address, @@port, VERSION(),
                           @@shared_memory_base_name, CURRENT_USER()
                    """)) {
                if (!rows.next() || !schema.equals(rows.getString(1)) || !uuid.equalsIgnoreCase(rows.getString(2))
                        || !datadir.equals(Path.of(rows.getString(3)).toRealPath()) || !"127.0.0.1".equals(rows.getString(4))
                        || port != rows.getInt(5) || !rows.getString(6).startsWith("8.0.") || !marker.equals(rows.getString(7))
                        || !("rehearsal_" + token + "@127.0.0.1").equals(rows.getString(8))) {
                    throw new SQLException("Connection does not match the isolated MySQL identity");
                }
            }
            String principal = "`rehearsal_" + token + "`@`127.0.0.1`";
            Set<String> schemas = new HashSet<>();
            try (var grants = command.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (grants.next()) {
                    String grant = grants.getString(1);
                    if (grant.equals("GRANT USAGE ON *.* TO " + principal)) {
                        continue;
                    }
                    var parsed = SCHEMA_GRANT.matcher(grant);
                    if (!parsed.matches() || !principal.equals(parsed.group(3))
                            || !FIXTURE_PRIVILEGES.equals(new HashSet<>(java.util.Arrays.asList(parsed.group(1).split(", "))))) {
                        throw new SQLException("Unexpected privilege on isolated MySQL account");
                    }
                    schemas.add(parsed.group(2));
                }
            }
            var expected = new HashSet<String>();
            for (String fixture : FIXTURES) {
                expected.add(schemaName(fixture).replace("_", "\\_"));
            }
            if (!expected.equals(schemas)) {
                throw new SQLException("MySQL grants are not confined to the launcher-created fixture schemas");
            }
        } catch (IOException | RuntimeException failure) {
            throw new SQLException("Unable to prove isolated MySQL identity", failure);
        }
    }

    private Connection guardConnection(Connection connection, String schema) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, arguments) -> {
                    String name = method.getName();
                    if ((name.equals("setCatalog") || name.equals("setSchema")) && !schema.equals(arguments[0])) {
                        throw new SQLException("Switching away from the verified fixture schema is forbidden");
                    }
                    if (name.equals("commit") || (name.equals("setAutoCommit") && Boolean.TRUE.equals(arguments[0]))) {
                        verify(connection, schema);
                    }
                    if (name.equals("unwrap") || name.equals("isWrapperFor")) {
                        return wrapperMethod(proxy, name, (Class<?>) arguments[0]);
                    }
                    Object result = invoke(connection, method, arguments);
                    if (result instanceof Statement statement) {
                        return guardStatement(connection, (Connection) proxy, statement, schema);
                    }
                    if (result instanceof DatabaseMetaData metadata) {
                        return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[]{DatabaseMetaData.class},
                                (wrapped, call, args) -> call.getName().equals("getConnection") ? proxy : invoke(metadata, call, args));
                    }
                    return result;
                });
    }

    private Object guardStatement(Connection connection, Connection exposed, Statement statement, String schema) {
        Class<?> type = Statement.class;
        if (statement instanceof CallableStatement) {
            type = CallableStatement.class;
        } else if (statement instanceof PreparedStatement) {
            type = PreparedStatement.class;
        }
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
            String name = method.getName();
            if (name.equals("getConnection")) {
                return exposed;
            }
            if (name.equals("unwrap") || name.equals("isWrapperFor")) {
                return wrapperMethod(proxy, name, (Class<?>) arguments[0]);
            }
            if (name.startsWith("execute")) {
                verify(connection, schema);
            }
            return invoke(statement, method, arguments);
        });
    }

    private static Object wrapperMethod(Object proxy, String method, Class<?> type) throws SQLException {
        if (method.equals("isWrapperFor")) {
            return type.isInstance(proxy);
        }
        if (type.isInstance(proxy)) {
            return proxy;
        }
        throw new SQLException("Unwrapping the verified MySQL session is forbidden");
    }

    private static Object invoke(Object target, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
