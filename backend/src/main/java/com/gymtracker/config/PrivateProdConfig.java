package com.gymtracker.config;

import com.gymtracker.security.AuthRateLimitProperties;
import com.gymtracker.security.CorsProperties;
import com.gymtracker.security.TrustedProxyProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.autoconfigure.orm.jpa.JpaProperties;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationProperties;
import org.springframework.boot.autoconfigure.web.ErrorProperties;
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
import org.springframework.util.StringUtils;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Fail-closed configuration guard for the {@code private-prod} profile.
 *
 * <p>Uses Spring Boot's {@link Binder} so relaxed-binding variants (camelCase, kebab-case,
 * indexed properties, environment variables) cannot bypass startup checks, enforces hardened
 * session cookies, CORS, rate limiting, logging, and trusted proxy boundaries, disables
 * runtime DDL/SQL-init/Flyway, and sanitizes all database startup errors.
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
                    || properties.entrySet().stream().anyMatch(
                            e -> isUnsafeHibernateOrJpaProperty(e.getKey(), e.getValue()))) {
                throw new IllegalStateException("private-prod requires Hibernate validation only.");
            }
        };
    }

    static ValidatedDatabaseSettings validateAll(Environment env) {
        Binder binder = Binder.get(env);
        verifyProfileHardening(env, binder);
        verifyProxyHardening(binder);
        return verifyDatabaseSettings(env);
    }

    private static void verifyProfileHardening(Environment env, Binder binder) {
        if (env.acceptsProfiles(Profiles.of("demo", "cutover"))) {
            throw new IllegalStateException("private-prod cannot be combined with demo or cutover profiles.");
        }

        verifyDatasourceAndSchemaGuards(binder);
        verifyServerAndErrorHardening(binder);
        verifySessionAndCookieHardening(binder);
        verifySecurityAndLoggingHardening(env, binder);
    }

    private static void verifyDatasourceAndSchemaGuards(Binder binder) {
        DataSourceProperties datasource = bindOrThrow(
                binder, "spring.datasource", DataSourceProperties.class,
                "Unsafe private-prod datasource override.");
        String dsUrl = datasource.getUrl();
        String dsUsername = datasource.getUsername();
        String dsPassword = datasource.getPassword();
        String dsJndi = datasource.getJndiName();
        if (!"jdbc:invalid:private-prod".equals(dsUrl)
                || (dsUsername != null && !dsUsername.isEmpty())
                || (dsPassword != null && !dsPassword.isEmpty())
                || (dsJndi != null && !dsJndi.isBlank())) {
            throw new IllegalStateException("Unsafe private-prod datasource override.");
        }

        JpaProperties jpa = bindOrThrow(
                binder, "spring.jpa", JpaProperties.class,
                "Unsafe private-prod schema or initialization configuration.");
        HibernateProperties hibernate = bindOrThrow(
                binder, "spring.jpa.hibernate", HibernateProperties.class,
                "Unsafe private-prod schema or initialization configuration.");
        SqlInitializationProperties sqlInit = bindOrThrow(
                binder, "spring.sql.init", SqlInitializationProperties.class,
                "Unsafe private-prod schema or initialization configuration.");

        Boolean deferInit = bindNullable(
                binder, "spring.jpa.defer-datasource-initialization", Boolean.class,
                "Unsafe private-prod schema or initialization configuration.");
        Boolean flywayEnabled = bindNullable(
                binder, "spring.flyway.enabled", Boolean.class,
                "Unsafe private-prod schema or initialization configuration.");
        Boolean flywayBaseline = bindNullable(
                binder, "spring.flyway.baseline-on-migrate", Boolean.class,
                "Unsafe private-prod schema or initialization configuration.");
        Boolean flywayCleanDisabled = bindNullable(
                binder, "spring.flyway.clean-disabled", Boolean.class,
                "Unsafe private-prod schema or initialization configuration.");

        if (!"validate".equals(hibernate.getDdlAuto())
                || jpa.isGenerateDdl()
                || jpa.isShowSql()
                || !Boolean.FALSE.equals(jpa.getOpenInView())
                || !Boolean.FALSE.equals(deferInit)
                || sqlInit.getMode() != DatabaseInitializationMode.NEVER
                || !Boolean.FALSE.equals(flywayEnabled)
                || !Boolean.FALSE.equals(flywayBaseline)
                || !Boolean.TRUE.equals(flywayCleanDisabled)
                || hasUnsafeJpaPropertyOverride(jpa.getProperties())) {
            throw new IllegalStateException("Unsafe private-prod schema or initialization configuration.");
        }
    }

    private static void verifyServerAndErrorHardening(Binder binder) {
        String rawAddress = bindNullable(
                binder, "server.address", String.class,
                "private-prod server.address must be loopback or RFC1918/RFC4193 private IP.");
        if (!isLoopbackOrPrivateAddress(rawAddress)) {
            throw new IllegalStateException("private-prod server.address must be loopback or RFC1918/RFC4193 private IP.");
        }

        ServerProperties server = bindOrThrow(
                binder, "server", ServerProperties.class,
                "Invalid private-prod server configuration.");
        Integer serverPort = server.getPort();
        if (serverPort == null || serverPort < 1024 || serverPort > 65535) {
            throw new IllegalStateException("Invalid private-prod server.port.");
        }
        ServerProperties.ForwardHeadersStrategy forwardStrategy = server.getForwardHeadersStrategy();
        if (forwardStrategy != ServerProperties.ForwardHeadersStrategy.NONE) {
            throw new IllegalStateException("private-prod requires server.forward-headers-strategy=none.");
        }
        if (hasAnyRemoteIpConfiguration(binder, server.getTomcat().getRemoteip())) {
            throw new IllegalStateException(
                    "private-prod forbids server.tomcat.remoteip.* configuration; use gym.security.proxy.* instead.");
        }
        ErrorProperties error = server.getError();
        if (error.getIncludeMessage() != ErrorProperties.IncludeAttribute.NEVER
                || error.getIncludeBindingErrors() != ErrorProperties.IncludeAttribute.NEVER
                || error.getIncludeStacktrace() != ErrorProperties.IncludeAttribute.NEVER
                || error.isIncludeException()) {
            throw new IllegalStateException("private-prod must never expose error details or stack traces.");
        }
    }

    private static void verifySessionAndCookieHardening(Binder binder) {
        Session session = bindOrThrow(
                binder, "server.servlet.session", Session.class,
                "Unsafe private-prod session cookie configuration.");

        Set<Session.SessionTrackingMode> trackingModes = session.getTrackingModes();
        if (!Set.of(Session.SessionTrackingMode.COOKIE).equals(trackingModes)) {
            throw new IllegalStateException("private-prod requires cookie-only session tracking.");
        }

        Session.Cookie cookie = session.getCookie();
        if (!"JSESSIONID".equals(cookie.getName())
                || !"/".equals(cookie.getPath())
                || !Boolean.TRUE.equals(cookie.getHttpOnly())
                || !Boolean.TRUE.equals(cookie.getSecure())
                || cookie.getSameSite() != Cookie.SameSite.LAX) {
            throw new IllegalStateException("Unsafe private-prod session cookie configuration.");
        }

        Duration timeout = session.getTimeout();
        if (timeout == null || timeout.compareTo(MIN_SESSION_TIMEOUT) < 0 || timeout.compareTo(MAX_SESSION_TIMEOUT) > 0) {
            throw new IllegalStateException("private-prod session timeout must be between 5m and 120m.");
        }
    }

    private static void verifySecurityAndLoggingHardening(Environment env, Binder binder) {
        AuthRateLimitProperties rateLimit = bindOrThrow(
                binder, "gym.security.rate-limit", AuthRateLimitProperties.class,
                "private-prod requires gym.security.rate-limit.enabled=true.");
        if (!rateLimit.isEnabled()) {
            throw new IllegalStateException("private-prod requires gym.security.rate-limit.enabled=true.");
        }

        CorsProperties corsProperties = bindOrThrow(
                binder, "gym.security.cors", CorsProperties.class,
                "private-prod requires empty gym.security.cors.allowed-origins.");
        if (!corsProperties.getAllowedOrigins().isEmpty()) {
            throw new IllegalStateException("private-prod requires empty gym.security.cors.allowed-origins.");
        }

        PrivateProdLoggingEnvironmentPostProcessor.verifyLoggingPolicy(env, binder);

        String rawLogDir = bindNullable(
                binder, "gym.logging.dir", String.class,
                "Missing or invalid GYM_LOG_DIR / gym.logging.dir in private-prod.");
        PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(rawLogDir);
    }

    private static void verifyProxyHardening(Binder binder) {
        TrustedProxyProperties proxyProperties = bindOrThrow(
                binder, "gym.security.proxy", TrustedProxyProperties.class,
                "Invalid gym.security.proxy configuration in private-prod.");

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

    static HikariDataSource createPool(ValidatedDatabaseSettings settings) {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(settings.jdbcUrl());
        pool.setUsername(settings.username());
        pool.setPassword(settings.password());
        pool.setConnectionTimeout(4000);
        pool.setValidationTimeout(2000);
        pool.setMaximumPoolSize(10);
        pool.setMinimumIdle(0);
        return pool;
    }

    private static HikariDataSource openAndVerifyRealConnection(ValidatedDatabaseSettings settings) {
        return openAndVerifyPool(() -> createPool(settings), settings.schema());
    }

    static HikariDataSource openAndVerifyPool(
            Supplier<HikariDataSource> poolSupplier, String expectedSchema) {
        HikariDataSource pool = null;
        boolean verified;
        try {
            pool = poolSupplier.get();
            try (Connection connection = pool.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(2);
                try (ResultSet rs = statement.executeQuery("SELECT 1, DATABASE()")) {
                    verified = rs.next() && rs.getInt(1) == 1 && expectedSchema.equals(rs.getString(2));
                }
            }
        } catch (SQLException failure) {
            closeQuietly(pool);
            throw new IllegalStateException(
                    "Unable to verify the private-prod database connection (sql_state="
                            + sanitizeSqlState(failure.getSQLState()) + ").");
        } catch (Exception failure) {
            closeQuietly(pool);
            throw new IllegalStateException(
                    "Unable to verify the private-prod database connection (error_type="
                            + sanitizeIdentifier(failure.getClass().getSimpleName()) + ").");
        }
        if (!verified) {
            closeQuietly(pool);
            throw new IllegalStateException(
                    "Unable to verify the private-prod database connection (schema_mismatch).");
        }
        return pool;
    }

    private static void closeQuietly(HikariDataSource pool) {
        if (pool != null) {
            try {
                pool.close();
            } catch (RuntimeException ignored) {
                // Closing failure must never mask the sanitized startup error or leak configuration details.
            }
        }
    }

    private static <T> T bindOrThrow(Binder binder, String prefix, Class<T> type, String errorMessage) {
        try {
            return binder.bindOrCreate(prefix, type);
        } catch (BindException ex) {
            throw new IllegalStateException(errorMessage);
        }
    }

    private static <T> T bindNullable(Binder binder, String prefix, Class<T> type, String errorMessage) {
        try {
            return binder.bind(prefix, type).orElse(null);
        } catch (BindException ex) {
            throw new IllegalStateException(errorMessage);
        }
    }

    private static boolean hasAnyRemoteIpConfiguration(Binder binder, ServerProperties.Tomcat.Remoteip remoteip) {
        if (StringUtils.hasText(remoteip.getProtocolHeader())
                || StringUtils.hasText(remoteip.getRemoteIpHeader())
                || StringUtils.hasText(remoteip.getTrustedProxies())) {
            return true;
        }
        try {
            return binder.bind("server.tomcat.remoteip", Bindable.mapOf(String.class, Object.class))
                    .map(map -> !map.isEmpty())
                    .orElse(false);
        } catch (BindException ex) {
            return true;
        }
    }

    static boolean hasUnsafeJpaPropertyOverride(Map<String, String> jpaProperties) {
        if (jpaProperties == null || jpaProperties.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String> entry : jpaProperties.entrySet()) {
            if (isUnsafeHibernateOrJpaProperty(entry.getKey(), entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    static boolean isUnsafeHibernateOrJpaProperty(String rawKey, Object rawValue) {
        if (rawKey == null) {
            return false;
        }
        String key = rawKey.strip().toLowerCase(Locale.ROOT);
        String canonical = key.replace('-', '_');
        String compact = canonical.replace("_", "");
        String val = rawValue == null ? "" : String.valueOf(rawValue).strip();
        if ("hibernate.hbm2ddl.auto".equals(key)) {
            return !"validate".equals(val);
        }
        if ("hibernate.show_sql".equals(canonical) || "hibernate.showsql".equals(compact)) {
            return !"false".equalsIgnoreCase(val);
        }
        return "hibernate.log_slow_query".equals(canonical)
                || "hibernate.logslowquery".equals(compact)
                || "hibernate.schema_management_tool".equals(canonical)
                || "hibernate.schemamanagementtool".equals(compact)
                || key.startsWith("hibernate.hbm2ddl.")
                || key.startsWith("hibernate.connection.")
                || "hibernate.connection".equals(key)
                || canonical.matches("(jakarta|javax)\\.persistence\\.(jdbc|schema_generation)\\..+")
                || canonical.matches("(jakarta|javax)\\.persistence\\.(sql_load_script_source|create_database_schemas|schema_generation_connection|jta_data_source|non_jta_data_source)")
                || compact.matches("(jakarta|javax)\\.persistence\\.(sqlloadscriptsource|createdatabaseschemas|schemagenerationconnection|jtadatasource|nonjtadatasource)");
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

    private static String sanitizeSqlState(String sqlState) {
        if (sqlState != null && sqlState.matches("^[A-Za-z0-9]{1,8}$")) {
            return sqlState;
        }
        return "unknown";
    }

    private static String sanitizeIdentifier(String raw) {
        if (raw != null && raw.matches("^[A-Za-z0-9_]{1,64}$")) {
            return raw;
        }
        return "Unknown";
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
        if (forbidDbAccountNames) {
            if (lower.equals("root") || lower.equals("admin")) {
                return false;
            }
            if (value.length() < 32 && (lower.contains("root") || lower.contains("admin"))) {
                return false;
            }
        }
        return true;
    }
}
