package com.gymtracker.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Enforces {@code private-prod} logging policy ({@code logging.config}, {@code debug}/{@code trace},
 * logging groups, protected ancestor/descendant logger levels, audit logger availability, and
 * {@code GYM_LOG_DIR} / {@code gym.logging.dir}) after {@code application-private-prod.yml} loads and
 * strictly before {@code LoggingApplicationListener} initializes {@code logback-spring.xml}.
 */
public class PrivateProdLoggingEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final List<String> REQUIRED_OFF_LOGGERS = List.of(
            "org.hibernate.sql",
            "org.hibernate.sql_slow",
            "org.hibernate.orm.jdbc.bind",
            "org.hibernate.orm.jdbc.extract",
            "org.hibernate.engine.jdbc.spi.sqlexceptionhelper",
            "org.hibernate.tool.hbm2ddl",
            "org.springframework.jdbc.core",
            "org.jooq");
    private static final List<String> OPTIONAL_OFF_LOGGERS = List.of(
            "org.hibernate.sql.slow");
    private static final List<String> REQUIRED_WEB_ERROR_OR_OFF_LOGGERS = List.of(
            "org.springframework.web",
            "org.springframework.http",
            "org.springframework.core.codec");
    private static final Set<String> PROTECTED_ANCESTOR_LOGGERS = Set.of(
            "root",
            "org",
            "org.springframework",
            "org.springframework.core",
            "org.springframework.jdbc",
            "com",
            "com.gymtracker",
            "com.gymtracker.security");
    private static final String HIBERNATE_NAMESPACE = "org.hibernate";
    private static final String AUDIT_LOGGER_NAME = "com.gymtracker.security.audit";

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("private-prod"))) {
            return;
        }
        Binder binder = Binder.get(environment);
        verifyLoggingPolicy(environment, binder);
        String rawLogDir;
        try {
            rawLogDir = binder.bind("gym.logging.dir", String.class).orElse("");
        } catch (BindException ex) {
            throw new IllegalStateException("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod.");
        }
        validateLogDirectory(rawLogDir);
    }

    static void verifyLoggingPolicy(Environment env, Binder binder) {
        verifyNoCustomLoggingConfig(env, binder);
        verifyNoDebugOrTraceSwitches(env, binder);
        try {
            boolean hasCustomGroups = binder.bind("logging.group", Bindable.mapOf(String.class, Object.class))
                    .map(map -> !map.isEmpty())
                    .orElse(false);
            if (hasCustomGroups) {
                throw new IllegalStateException("private-prod forbids custom logging.group.* definitions.");
            }
        } catch (BindException ex) {
            throw new IllegalStateException("private-prod forbids custom logging.group.* definitions.");
        }

        Map<String, String> logLevels = binder.bind("logging.level", Bindable.mapOf(String.class, String.class))
                .orElseGet(Map::of);
        Set<String> confirmedOff = new HashSet<>();
        Set<String> confirmedWeb = new HashSet<>();
        boolean confirmedHibernate = false;
        boolean confirmedAudit = false;

        for (Map.Entry<String, String> entry : logLevels.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String lowerKey = entry.getKey().strip().toLowerCase(Locale.ROOT);
            String val = entry.getValue() == null ? "" : entry.getValue().strip();

            if ("sql".equals(lowerKey)
                    || matchesAnyNamespace(lowerKey, REQUIRED_OFF_LOGGERS)
                    || matchesAnyNamespace(lowerKey, OPTIONAL_OFF_LOGGERS)) {
                if (!"OFF".equalsIgnoreCase(val)) {
                    throw new IllegalStateException("private-prod requires SQL and JDBC bind logging to remain OFF.");
                }
                if (REQUIRED_OFF_LOGGERS.contains(lowerKey)) {
                    confirmedOff.add(lowerKey);
                }
            } else if (matchesLoggerNamespace(lowerKey, HIBERNATE_NAMESPACE)) {
                if (!isWarnErrorOrOff(val)) {
                    throw new IllegalStateException(
                            "private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.");
                }
                if (HIBERNATE_NAMESPACE.equals(lowerKey)) {
                    confirmedHibernate = true;
                }
            } else if (matchesLoggerNamespace(lowerKey, "org.springframework.web")) {
                if (!isErrorOrOff(val)) {
                    throw new IllegalStateException(
                            "private-prod requires logging.level.org.springframework.web to be ERROR or OFF.");
                }
                if ("org.springframework.web".equals(lowerKey)) {
                    confirmedWeb.add(lowerKey);
                }
            } else if ("web".equals(lowerKey)
                    || matchesLoggerNamespace(lowerKey, "org.springframework.http")
                    || matchesLoggerNamespace(lowerKey, "org.springframework.core.codec")) {
                if (!isErrorOrOff(val)) {
                    throw new IllegalStateException(
                            "private-prod requires web, HTTP, and codec logging to be ERROR or OFF.");
                }
                if (REQUIRED_WEB_ERROR_OR_OFF_LOGGERS.contains(lowerKey)) {
                    confirmedWeb.add(lowerKey);
                }
            } else if (matchesLoggerNamespace(lowerKey, AUDIT_LOGGER_NAME)) {
                if (!"INFO".equalsIgnoreCase(val) && !"DEBUG".equalsIgnoreCase(val)) {
                    throw new IllegalStateException(
                            "private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.");
                }
                if (AUDIT_LOGGER_NAME.equals(lowerKey)) {
                    confirmedAudit = true;
                }
            } else if (PROTECTED_ANCESTOR_LOGGERS.contains(lowerKey)) {
                if (!isSafeAncestorLevel(val)) {
                    throw new IllegalStateException(
                            "private-prod forbids DEBUG or TRACE on ancestor logger '" + lowerKey + "'.");
                }
            }
        }

        if (!confirmedOff.containsAll(REQUIRED_OFF_LOGGERS)) {
            throw new IllegalStateException("private-prod requires SQL and JDBC bind logging to remain OFF.");
        }
        if (!confirmedHibernate) {
            throw new IllegalStateException(
                    "private-prod requires logging.level.org.hibernate to be WARN, ERROR, or OFF.");
        }
        if (!confirmedWeb.contains("org.springframework.web")) {
            throw new IllegalStateException(
                    "private-prod requires logging.level.org.springframework.web to be ERROR or OFF.");
        }
        if (!confirmedWeb.containsAll(REQUIRED_WEB_ERROR_OR_OFF_LOGGERS)) {
            throw new IllegalStateException(
                    "private-prod requires web, HTTP, and codec logging to be ERROR or OFF.");
        }
        if (!confirmedAudit) {
            throw new IllegalStateException(
                    "private-prod requires logging.level.com.gymtracker.security.audit to be INFO or DEBUG.");
        }
    }

    private static boolean matchesAnyNamespace(String lowerKey, List<String> namespaces) {
        for (String namespace : namespaces) {
            if (matchesLoggerNamespace(lowerKey, namespace)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesLoggerNamespace(String lowerKey, String namespace) {
        return lowerKey.equals(namespace) || lowerKey.startsWith(namespace + ".");
    }

    private static boolean isErrorOrOff(String level) {
        return "ERROR".equalsIgnoreCase(level) || "OFF".equalsIgnoreCase(level);
    }

    private static boolean isWarnErrorOrOff(String level) {
        return "WARN".equalsIgnoreCase(level) || isErrorOrOff(level);
    }

    private static boolean isSafeAncestorLevel(String level) {
        return "INFO".equalsIgnoreCase(level) || isWarnErrorOrOff(level);
    }

    static void verifyNoCustomLoggingConfig(Environment env, Binder binder) {
        String direct = env.getProperty("logging.config");
        if (direct != null && !direct.isBlank()) {
            throw new IllegalStateException("private-prod forbids overriding logging.config.");
        }
        try {
            BindResult<String> bound = binder.bind("logging.config", String.class);
            if (bound.isBound() && !bound.get().isBlank()) {
                throw new IllegalStateException("private-prod forbids overriding logging.config.");
            }
        } catch (BindException ex) {
            throw new IllegalStateException("private-prod forbids overriding logging.config.");
        }
    }

    static void verifyNoDebugOrTraceSwitches(Environment env, Binder binder) {
        if (isFlagActive(env, binder, "debug") || isFlagActive(env, binder, "trace")) {
            throw new IllegalStateException("private-prod forbids Spring Boot debug or trace logging switches.");
        }
    }

    private static boolean isFlagActive(Environment env, Binder binder, String flag) {
        String direct = env.getProperty(flag);
        if (direct != null && !"false".equals(direct)) {
            return true;
        }
        try {
            BindResult<String> bound = binder.bind(flag, String.class);
            return bound.isBound() && !"false".equals(bound.get());
        } catch (BindException ex) {
            return true;
        }
    }

    public static Path validateLogDirectory(String rawLogDir) {
        return validateLogDirectory(rawLogDir, Path::of);
    }

    static Path validateLogDirectory(String rawLogDir, Function<String, Path> pathParser) {
        if (rawLogDir == null || rawLogDir.isBlank()) {
            throw new IllegalStateException("Missing or blank GYM_LOG_DIR / gym.logging.dir in private-prod.");
        }
        String candidate = rawLogDir.strip();
        if (hasLeadingUncPrefix(candidate)) {
            throw new IllegalStateException(
                    "Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: network/UNC paths are not allowed.");
        }
        if (candidate.contains("..") || candidate.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7F)) {
            throw new IllegalStateException(
                    "Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: path traversal or control characters are not allowed.");
        }
        Path parsed;
        try {
            parsed = pathParser.apply(candidate);
        } catch (InvalidPathException ex) {
            throw new IllegalStateException("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod.");
        }
        Path root = parsed.getRoot();
        if (root != null && hasLeadingUncPrefix(root.toString())) {
            throw new IllegalStateException(
                    "Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: network/UNC paths are not allowed.");
        }
        if (!parsed.isAbsolute()) {
            throw new IllegalStateException(
                    "GYM_LOG_DIR / gym.logging.dir in private-prod must be an explicit absolute path.");
        }
        if (parsed.getNameCount() == 0) {
            throw new IllegalStateException("Invalid GYM_LOG_DIR / gym.logging.dir in private-prod.");
        }
        for (Path segment : parsed) {
            if ("..".equals(segment.toString())) {
                throw new IllegalStateException(
                        "Invalid GYM_LOG_DIR / gym.logging.dir in private-prod: path traversal or control characters are not allowed.");
            }
        }
        return parsed.normalize();
    }

    private static boolean hasLeadingUncPrefix(String value) {
        return value.length() >= 2 && isSlash(value.charAt(0)) && isSlash(value.charAt(1));
    }

    private static boolean isSlash(char ch) {
        return ch == '/' || ch == '\\';
    }
}
