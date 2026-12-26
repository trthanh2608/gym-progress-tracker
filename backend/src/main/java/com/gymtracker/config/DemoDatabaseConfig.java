package com.gymtracker.config;

import com.gymtracker.security.AuthRateLimitProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.autoconfigure.orm.jpa.JpaProperties;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationProperties;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.web.server.Cookie;
import org.springframework.boot.web.servlet.server.Session;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
@Profile("demo")
public class DemoDatabaseConfig {
    private static final Set<String> IDENTITY_INDEXES = Set.of(
            "uq_users_username_identity:username_identity", "uq_users_email_identity:email_identity");

    @Bean(destroyMethod = "close")
    HikariDataSource demoDataSource(Environment env) {
        verifyProfile(env);
        String schema = required(env, "SCHEMA", "gym_demo_[a-f0-9]{16}");
        String user = required(env, "USER", "gym_demo_app_[a-f0-9]{16}");
        String password = required(env, "PASSWORD", "[a-f0-9]{32,64}");
        String uuid = required(env, "UUID", "(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        int port = Integer.parseInt(required(env, "PORT", "[0-9]{4,5}"));
        if (port < 1024 || port == 3306 || port > 65535) {
            throw new IllegalStateException("Demo requires a dedicated MySQL port.");
        }
        Path datadir = verifiedPath(required(env, "DATADIR", ".+"));
        String jdbcUrl = "jdbc:mysql://127.0.0.1:" + port + "/" + schema
                + "?sslMode=REQUIRED&connectionTimeZone=UTC&allowLoadLocalInfile=false&connectTimeout=3000";

        HikariDataSource pool = createPool(jdbcUrl, user, password);
        try (Connection connection = pool.getConnection()) {
            verifyIdentity(connection, schema, user, uuid, port, datadir);
            verifyGrants(connection, schema, user);
            verifyIndexes(connection);
            return pool;
        } catch (SQLException failure) {
            pool.close();
            throw new IllegalStateException("Unable to verify the demo MySQL connection.");
        } catch (RuntimeException failure) {
            pool.close();
            throw failure;
        }
    }

    static HikariDataSource createPool(String jdbcUrl, String user, String password) {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(jdbcUrl);
        pool.setUsername(user);
        pool.setPassword(password);
        pool.setConnectionTimeout(4000);
        pool.setValidationTimeout(2000);
        pool.setMaximumPoolSize(5);
        pool.setMinimumIdle(0);
        return pool;
    }

    private static void verifyProfile(Environment env) {
        if (env.acceptsProfiles(Profiles.of("cutover", "private-prod"))) {
            throw new IllegalStateException("Unsafe demo profile or datasource override.");
        }
        Binder binder = Binder.get(env);
        try {
            DataSourceProperties ds = binder.bindOrCreate("spring.datasource", DataSourceProperties.class);
            JpaProperties jpa = binder.bindOrCreate("spring.jpa", JpaProperties.class);
            HibernateProperties hibernate = binder.bindOrCreate("spring.jpa.hibernate", HibernateProperties.class);
            Boolean deferInit = binder.bind("spring.jpa.defer-datasource-initialization", Boolean.class).orElse(null);
            SqlInitializationProperties sqlInit = binder.bindOrCreate("spring.sql.init", SqlInitializationProperties.class);
            Boolean flywayEnabled = binder.bind("spring.flyway.enabled", Boolean.class).orElse(null);
            String serverAddress = binder.bind("server.address", String.class).orElse("");
            ServerProperties.ForwardHeadersStrategy forwardStrategy = binder.bind(
                            "server.forward-headers-strategy", ServerProperties.ForwardHeadersStrategy.class)
                    .orElse(null);
            boolean hasRemoteIp = binder.bind("server.tomcat.remoteip", Bindable.mapOf(String.class, Object.class))
                    .map(map -> !map.isEmpty())
                    .orElse(false);
            AuthRateLimitProperties rateLimit = binder.bindOrCreate("gym.security.rate-limit", AuthRateLimitProperties.class);
            Session session = binder.bindOrCreate("server.servlet.session", Session.class);
            Session.Cookie cookie = session.getCookie();
            java.util.Set<Session.SessionTrackingMode> trackingModes = session.getTrackingModes();

            if (!"jdbc:invalid:demo".equals(ds.getUrl())
                    || (ds.getUsername() != null && !ds.getUsername().isEmpty())
                    || (ds.getPassword() != null && !ds.getPassword().isEmpty())
                    || ds.getJndiName() != null
                    || !"validate".equals(hibernate.getDdlAuto())
                    || jpa.isGenerateDdl()
                    || jpa.isShowSql()
                    || !Boolean.FALSE.equals(deferInit)
                    || sqlInit.getMode() != DatabaseInitializationMode.NEVER
                    || !Boolean.FALSE.equals(flywayEnabled)
                    || !"127.0.0.1".equals(serverAddress)
                    || forwardStrategy != ServerProperties.ForwardHeadersStrategy.NONE
                    || hasRemoteIp
                    || !rateLimit.isEnabled()
                    || session.getTimeout() == null
                    || session.getTimeout().isZero()
                    || session.getTimeout().isNegative()
                    || trackingModes == null
                    || !java.util.Set.of(Session.SessionTrackingMode.COOKIE).equals(trackingModes)
                    || !"JSESSIONID".equals(cookie.getName())
                    || !"/".equals(cookie.getPath())
                    || !Boolean.TRUE.equals(cookie.getSecure())
                    || !Boolean.TRUE.equals(cookie.getHttpOnly())
                    || cookie.getSameSite() != Cookie.SameSite.LAX
                    || PrivateProdConfig.hasUnsafeJpaPropertyOverride(jpa.getProperties())) {
                throw new IllegalStateException("Unsafe demo profile or datasource override.");
            }
        } catch (BindException ex) {
            throw new IllegalStateException("Unsafe demo profile or datasource override.");
        }
    }

    @Bean
    HibernatePropertiesCustomizer demoSchemaValidation() {
        return properties -> {
            if (!"validate".equals(properties.get("hibernate.hbm2ddl.auto"))
                    || properties.entrySet().stream().anyMatch(
                            e -> PrivateProdConfig.isUnsafeHibernateOrJpaProperty(e.getKey(), e.getValue()))) {
                throw new IllegalStateException("Demo requires Hibernate validation only.");
            }
        };
    }

    private static String required(Environment env, String field, String pattern) {
        String key = "GYM_DEMO_DB_" + field;
        String value = env.getProperty(key);
        if (value == null || !value.matches(pattern)) {
            throw new IllegalStateException("Missing or invalid " + key + ".");
        }
        return value;
    }

    private static Path verifiedPath(String value) {
        try {
            Path path = Path.of(value);
            if (path.isAbsolute()) return path.toRealPath();
        } catch (IOException | IllegalArgumentException ignored) {
            // Keep local paths and connection details out of startup errors.
        }
        throw new IllegalStateException("Invalid demo MySQL data directory.");
    }

    private static void verifyIdentity(Connection connection, String schema, String user, String uuid,
                                       int port, Path datadir) throws SQLException {
        try (var statement = connection.createStatement(); var row = statement.executeQuery("""
                SELECT DATABASE(), CURRENT_USER(), @@server_uuid, @@datadir, @@bind_address, @@port, VERSION()
                """)) {
            if (!row.next() || !schema.equals(row.getString(1)) || !(user + "@127.0.0.1").equals(row.getString(2))
                    || !uuid.equalsIgnoreCase(row.getString(3)) || !datadir.equals(verifiedPath(row.getString(4)))
                    || !"127.0.0.1".equals(row.getString(5)) || port != row.getInt(6)
                    || !row.getString(7).startsWith("8.0.")) {
                throw new IllegalStateException("MySQL identity does not match the disposable demo target.");
            }
        }
    }

    private static void verifyGrants(Connection connection, String schema, String user) throws SQLException {
        String principal = "`" + user + "`@`127.0.0.1`";
        String schemaGrant = "GRANT SELECT, INSERT, UPDATE, DELETE ON `" + schema.replace("_", "\\_")
                + "`.* TO " + principal;
        Set<String> grants = new HashSet<>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
            while (rows.next()) grants.add(rows.getString(1));
        }
        if (!grants.equals(Set.of("GRANT USAGE ON *.* TO " + principal, schemaGrant))) {
            throw new IllegalStateException("Demo MySQL account requires only schema-scoped read and write grants.");
        }
    }

    private static void verifyIndexes(Connection connection) throws SQLException {
        Set<String> indexes = new HashSet<>();
        int rowsFound = 0;
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("""
                SELECT s.index_name, s.column_name, s.non_unique, s.seq_in_index, s.sub_part,
                       c.extra, c.generation_expression, c.collation_name
                FROM information_schema.statistics s
                JOIN information_schema.columns c USING (table_schema, table_name, column_name)
                WHERE s.table_schema = DATABASE() AND s.table_name = 'users'
                  AND s.index_name IN ('uq_users_username_identity', 'uq_users_email_identity')
                """)) {
            var expressions = Map.of("username_identity", "upper(`username`)", "email_identity", "upper(`email`)");
            while (rows.next()) {
                rowsFound++;
                String column = rows.getString(2);
                if (rows.getInt(3) == 0 && rows.getInt(4) == 1 && rows.getObject(5) == null
                        && "VIRTUAL GENERATED".equals(rows.getString(6))
                        && rows.getString(7).equalsIgnoreCase(expressions.get(column))
                        && "utf8mb4_0900_ai_ci".equals(rows.getString(8))) {
                    indexes.add(rows.getString(1) + ":" + column);
                }
            }
        }
        if (rowsFound != 2 || !indexes.equals(IDENTITY_INDEXES)) {
            throw new IllegalStateException("Demo schema is missing the approved Strategy B unique indexes.");
        }
    }
}
