package com.gymtracker.config;

import com.gymtracker.security.CorsProperties;
import com.gymtracker.security.TrustedProxyProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fail-closed configuration guard for the {@code private-prod} profile.
 *
 * <p>Prevents accidental fallback to development defaults, requires verified private network
 * binding, hardens session cookies and CORS, requires trusted-proxy enforcement and strong
 * secrets, disables runtime DDL/SQL-init/Flyway, and verifies database connectivity before startup.
 */
@Configuration(proxyBeanMethods = false)
@Profile("private-prod")
public class PrivateProdConfig {

    private static final Pattern DB_SCHEMA_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{1,64}$");
    private static final Pattern DB_USER_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{1,64}$");
    private static final Set<String> PERMITTED_SSL_MODES = Set.of("VERIFY_IDENTITY", "VERIFY_CA");
    private static final List<String> FORBIDDEN_SECRET_MARKERS = List.of(
            "change-me", "change_me", "replace-me", "replace_me",
            "placeholder", "example", "password", "secret", "default");
    private static final Duration MIN_SESSION_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration MAX_SESSION_TIMEOUT = Duration.ofMinutes(120);

    @FunctionalInterface
    interface DataSourceConnector {
        HikariDataSource openAndVerify(ValidatedDatabaseSettings settings);
    }

    record ValidatedDatabaseSettings(
            String host,
            int port,
            String schema,
            String username,
            String password,
            String sslMode,
            String jdbcUrl) {
    }

    @Bean(destroyMethod = "close")
    HikariDataSource privateProdDataSource(
            Environment env, ObjectProvider<DataSourceConnector> connectorProvider) {
        ValidatedDatabaseSettings settings = validateAll(env);
        DataSourceConnector connector = connectorProvider.getIfAvailable(
                () -> PrivateProdConfig::openAndVerifyRealConnection);
        return connector.openAndVerify(settings);
    }

    @Bean
    HibernatePropertiesCustomizer privateProdSchemaValidation() {
        return properties -> {
            if (!"validate".equals(properties.get("hibernate.hbm2ddl.auto"))
                    || properties.keySet().stream().anyMatch(PrivateProdConfig::overridesSchemaValidation)) {
                throw new IllegalStateException("private-prod requires Hibernate validation only.");
            }
        };
    }

    static ValidatedDatabaseSettings validateAll(Environment env) {
        verifyProfileHardening(env);
        verifyProxyHardening(env);
        return verifyDatabaseSettings(env);
    }

    private static void verifyProfileHardening(Environment env) {
        if (env.acceptsProfiles(Profiles.of("demo", "cutover"))) {
            throw new IllegalStateException("private-prod cannot be combined with demo or cutover profiles.");
        }
        if (!"jdbc:invalid:private-prod".equals(env.getProperty("spring.datasource.url"))
                || !env.getProperty("spring.datasource.username", "").isEmpty()
                || !env.getProperty("spring.datasource.password", "").isEmpty()
                || env.containsProperty("spring.datasource.jndi-name")) {
            throw new IllegalStateException("Unsafe private-prod datasource override.");
        }
        if (!"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                || !"false".equals(env.getProperty("spring.jpa.generate-ddl"))
                || !"false".equals(env.getProperty("spring.jpa.show-sql"))
                || !"false".equals(env.getProperty("spring.jpa.defer-datasource-initialization"))
                || !"never".equals(env.getProperty("spring.sql.init.mode"))
                || !"false".equals(env.getProperty("spring.flyway.enabled"))
                || !"false".equals(env.getProperty("spring.flyway.baseline-on-migrate"))
                || !"true".equals(env.getProperty("spring.flyway.clean-disabled"))) {
            throw new IllegalStateException("Unsafe private-prod schema or initialization configuration.");
        }

        String bindAddress = env.getProperty("server.address");
        if (!isLoopbackOrPrivateAddress(bindAddress)) {
            throw new IllegalStateException("private-prod server.address must be loopback or RFC1918/RFC4193 private IP.");
        }
        int serverPort = parsePort(env.getProperty("server.port"), 1024, 65535);
        if (serverPort < 1024) {
            throw new IllegalStateException("Invalid private-prod server.port.");
        }
        if (!"none".equalsIgnoreCase(env.getProperty("server.forward-headers-strategy", "none"))) {
            throw new IllegalStateException("private-prod requires server.forward-headers-strategy=none.");
        }

        verifySessionAndCookieHardening(env);

        if (!"true".equalsIgnoreCase(env.getProperty("gym.security.rate-limit.enabled"))) {
            throw new IllegalStateException("private-prod requires gym.security.rate-limit.enabled=true.");
        }
        CorsProperties corsProperties = Binder.get(env)
                .bind("gym.security.cors", CorsProperties.class)
                .orElseGet(CorsProperties::new);
        if (!corsProperties.getAllowedOrigins().isEmpty()) {
            throw new IllegalStateException("private-prod requires empty gym.security.cors.allowed-origins.");
        }
        if (!"OFF".equalsIgnoreCase(env.getProperty("logging.level.org.hibernate.SQL"))
                || !"OFF".equalsIgnoreCase(env.getProperty("logging.level.org.hibernate.orm.jdbc.bind"))) {
            throw new IllegalStateException("private-prod requires SQL and JDBC bind logging to remain OFF.");
        }
        String logDir = env.getProperty("gym.logging.dir", "logs");
        if (logDir.isBlank() || logDir.contains("..")
                || logDir.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7F)) {
            throw new IllegalStateException("Invalid gym.logging.dir in private-prod.");
        }
    }

    private static void verifySessionAndCookieHardening(Environment env) {
        if (!"cookie".equalsIgnoreCase(env.getProperty("server.servlet.session.tracking-modes"))) {
            throw new IllegalStateException("private-prod requires cookie-only session tracking.");
        }
        if (!"JSESSIONID".equals(env.getProperty("server.servlet.session.cookie.name"))
                || !"/".equals(env.getProperty("server.servlet.session.cookie.path"))
                || !"true".equals(env.getProperty("server.servlet.session.cookie.http-only"))
                || !"true".equals(env.getProperty("server.servlet.session.cookie.secure"))
                || !"lax".equalsIgnoreCase(env.getProperty("server.servlet.session.cookie.same-site"))) {
            throw new IllegalStateException("Unsafe private-prod session cookie configuration.");
        }
        String rawTimeout = env.getProperty("server.servlet.session.timeout");
        if (rawTimeout == null || rawTimeout.isBlank()) {
            throw new IllegalStateException("private-prod requires server.servlet.session.timeout.");
        }
        Duration timeout;
        try {
            timeout = DurationStyle.detectAndParse(rawTimeout.strip());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid private-prod server.servlet.session.timeout.");
        }
        if (timeout.compareTo(MIN_SESSION_TIMEOUT) < 0 || timeout.compareTo(MAX_SESSION_TIMEOUT) > 0) {
            throw new IllegalStateException("private-prod session timeout must be between 5m and 120m.");
        }
    }

    private static void verifyProxyHardening(Environment env) {
        TrustedProxyProperties proxyProperties = Binder.get(env)
                .bind("gym.security.proxy", TrustedProxyProperties.class)
                .orElseGet(TrustedProxyProperties::new);

        if (proxyProperties.getMode() != TrustedProxyProperties.Mode.TRUSTED_PROXY
                || !proxyProperties.isRequireTrustedProxy()
                || !"https".equalsIgnoreCase(
                        proxyProperties.getTrustedProto() == null ? "" : proxyProperties.getTrustedProto().strip())) {
            throw new IllegalStateException(
                    "private-prod requires trusted-proxy mode, require-trusted-proxy=true, and trusted-proto=https.");
        }

        String sharedSecret = proxyProperties.getSharedSecret();
        if (!isStrongSecret(sharedSecret, 32, false)) {
            throw new IllegalStateException(
                    "Missing or weak GYM_PROXY_SHARED_SECRET / gym.security.proxy.shared-secret in private-prod.");
        }

        proxyProperties.validateAndResolve();
    }

    private static ValidatedDatabaseSettings verifyDatabaseSettings(Environment env) {
        String hostRaw = env.getProperty("GYM_PROD_DB_HOST");
        if (hostRaw == null || hostRaw.isBlank()) {
            throw new IllegalStateException("Missing or invalid GYM_PROD_DB_HOST.");
        }
        String host = hostRaw.strip();
        if (!TrustedProxyProperties.isValidHostLiteral(host.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("Missing or invalid GYM_PROD_DB_HOST.");
        }

        int port = parsePort(env.getProperty("GYM_PROD_DB_PORT"), 1, 65535);
        if (port < 1) {
            throw new IllegalStateException("Missing or invalid GYM_PROD_DB_PORT.");
        }

        String schemaRaw = env.getProperty("GYM_PROD_DB_SCHEMA");
        if (schemaRaw == null || !DB_SCHEMA_PATTERN.matcher(schemaRaw.strip()).matches()) {
            throw new IllegalStateException("Missing or invalid GYM_PROD_DB_SCHEMA.");
        }
        String schema = schemaRaw.strip();

        String userRaw = env.getProperty("GYM_PROD_DB_USER");
        if (userRaw == null || !DB_USER_PATTERN.matcher(userRaw.strip()).matches()
                || "root".equalsIgnoreCase(userRaw.strip())) {
            throw new IllegalStateException("Missing or invalid GYM_PROD_DB_USER.");
        }
        String username = userRaw.strip();

        String password = env.getProperty("GYM_PROD_DB_PASSWORD");
        if (!isStrongSecret(password, 16, true)) {
            throw new IllegalStateException("Missing or weak GYM_PROD_DB_PASSWORD.");
        }

        String sslModeRaw = env.getProperty("GYM_PROD_DB_SSL_MODE", "VERIFY_IDENTITY");
        String sslMode = sslModeRaw == null ? "" : sslModeRaw.strip().toUpperCase(Locale.ROOT);
        if (!PERMITTED_SSL_MODES.contains(sslMode)) {
            throw new IllegalStateException("Invalid GYM_PROD_DB_SSL_MODE; must be VERIFY_IDENTITY or VERIFY_CA.");
        }

        String jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + schema
                + "?sslMode=" + sslMode
                + "&connectionTimeZone=UTC"
                + "&allowLoadLocalInfile=false"
                + "&allowPublicKeyRetrieval=false"
                + "&connectTimeout=3000";

        return new ValidatedDatabaseSettings(host, port, schema, username, password, sslMode, jdbcUrl);
    }

    private static HikariDataSource openAndVerifyRealConnection(ValidatedDatabaseSettings settings) {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(settings.jdbcUrl());
        pool.setUsername(settings.username());
        pool.setPassword(settings.password());
        pool.setConnectionTimeout(4000);
        pool.setMaximumPoolSize(10);
        pool.setMinimumIdle(0);
        try (Connection connection = pool.getConnection();
             Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(2);
            try (ResultSet rs = statement.executeQuery("SELECT 1, DATABASE()")) {
                if (!rs.next() || rs.getInt(1) != 1 || !settings.schema().equals(rs.getString(2))) {
                    pool.close();
                    throw new IllegalStateException("Unable to verify the private-prod database connection.");
                }
            }
            return pool;
        } catch (SQLException failure) {
            pool.close();
            throw new IllegalStateException("Unable to verify the private-prod database connection.");
        } catch (RuntimeException failure) {
            pool.close();
            throw failure;
        }
    }

    private static boolean overridesSchemaValidation(String property) {
        return property.startsWith("hibernate.connection.")
                || property.matches("(jakarta|javax)\\.persistence\\.(jdbc|schema-generation)\\..+");
    }

    private static boolean isLoopbackOrPrivateAddress(String rawAddress) {
        String canonical = TrustedProxyProperties.parseIpLiteral(rawAddress);
        if (canonical == null || "0.0.0.0".equals(canonical) || "::".equals(canonical)) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(canonical);
            if (address.isAnyLocalAddress() || address.isMulticastAddress() || address.isLinkLocalAddress()) {
                return false;
            }
            if (address.isLoopbackAddress() || address.isSiteLocalAddress()) {
                return true;
            }
            byte[] bytes = address.getAddress();
            return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
        } catch (UnknownHostException ignored) {
            return false;
        }
    }

    private static int parsePort(String raw, int min, int max) {
        if (raw == null || !raw.strip().matches("^\\d{1,5}$")) {
            return -1;
        }
        int parsed = Integer.parseInt(raw.strip());
        return (parsed >= min && parsed <= max) ? parsed : -1;
    }

    private static boolean isStrongSecret(String value, int minLength, boolean forbidDbAccountNames) {
        if (value == null || value.isBlank() || value.length() < minLength
                || value.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        for (String marker : FORBIDDEN_SECRET_MARKERS) {
            if (lower.contains(marker)) {
                return false;
            }
        }
        if (forbidDbAccountNames && (lower.contains("root") || lower.contains("admin"))) {
            return false;
        }
        return true;
    }
}
