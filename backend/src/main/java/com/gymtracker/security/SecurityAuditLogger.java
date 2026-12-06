package com.gymtracker.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Emits single-line structured JSON security audit events without logging PII,
 * credentials, password hashes, session IDs, CSRF tokens, cookies, or secrets.
 */
public class SecurityAuditLogger {

    public static final String LOGGER_NAME = "com.gymtracker.security.audit";

    private static final int MAX_SAFE_TOKEN_LEN = 64;
    private static final long FALLBACK_THROTTLE_SECONDS = 60L;

    public enum Event {
        AUTH_LOGIN_SUCCESS,
        AUTH_LOGIN_FAILURE,
        AUTH_LOGIN_UNEXPECTED_FAILURE,
        AUTH_REGISTRATION_SUCCESS,
        AUTH_REGISTRATION_FAILURE,
        AUTH_LOGOUT_SUCCESS,
        RATE_LIMIT_EXCEEDED,
        CSRF_REJECTED,
        ACCESS_DENIED,
        SESSION_EXPIRED,
        TRUSTED_PROXY_REJECTED
    }

    private final Logger auditLog;
    private final Consumer<String> fallbackSink;
    private final Clock clock;
    private final byte[] clientHashSalt;
    private final AtomicLong droppedEventCount = new AtomicLong();
    private final AtomicLong lastFallbackEpochSeconds = new AtomicLong(Long.MIN_VALUE);

    public SecurityAuditLogger() {
        this(Clock.systemUTC());
    }

    public SecurityAuditLogger(Clock clock) {
        this(clock, LoggerFactory.getLogger(LOGGER_NAME));
    }

    SecurityAuditLogger(Clock clock, Logger auditLog) {
        this(clock, auditLog, System.err::println);
    }

    SecurityAuditLogger(Clock clock, Logger auditLog, Consumer<String> fallbackSink) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.fallbackSink = Objects.requireNonNull(fallbackSink, "fallbackSink must not be null");
        this.clientHashSalt = new byte[32];
        new SecureRandom().nextBytes(this.clientHashSalt);
    }

    public long getDroppedEventCount() {
        return droppedEventCount.get();
    }

    public void loginSuccess(HttpServletRequest request, Long userId) {
        logInfo(Event.AUTH_LOGIN_SUCCESS, request, Map.of("userRef", formatUserRef(userId)));
    }

    public void loginFailure(HttpServletRequest request) {
        // Identical reason for unknown username and wrong password to prevent account enumeration.
        logWarn(Event.AUTH_LOGIN_FAILURE, request, Map.of("reason", "invalid_credentials"));
    }

    public void loginUnexpectedFailure(HttpServletRequest request, Throwable error) {
        String errorType = error == null ? "Unknown" : sanitizeToken(error.getClass().getSimpleName());
        logError(Event.AUTH_LOGIN_UNEXPECTED_FAILURE, request, Map.of("errorType", errorType));
    }

    public void registrationSuccess(HttpServletRequest request, Long userId) {
        logInfo(Event.AUTH_REGISTRATION_SUCCESS, request, Map.of("userRef", formatUserRef(userId)));
    }

    public void registrationFailure(HttpServletRequest request, String reason) {
        logWarn(Event.AUTH_REGISTRATION_FAILURE, request, Map.of("reason", sanitizeToken(reason)));
    }

    public void logoutSuccess(HttpServletRequest request) {
        logInfo(Event.AUTH_LOGOUT_SUCCESS, request, Map.of());
    }

    public void rateLimitExceeded(HttpServletRequest request, String endpointLabel, long retryAfterSeconds) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("endpoint", sanitizeToken(endpointLabel));
        fields.put("retryAfterSeconds", retryAfterSeconds);
        logWarn(Event.RATE_LIMIT_EXCEEDED, request, fields);
    }

    public void csrfRejected(HttpServletRequest request) {
        logWarn(Event.CSRF_REJECTED, request, Map.of("reason", "invalid_or_missing_csrf"));
    }

    public void accessDenied(HttpServletRequest request) {
        logWarn(Event.ACCESS_DENIED, request, Map.of("reason", "forbidden"));
    }

    public void sessionExpired(HttpServletRequest request) {
        logInfo(Event.SESSION_EXPIRED, request, Map.of("reason", "invalid_or_expired_session"));
    }

    public void trustedProxyRejected(HttpServletRequest request, String reason) {
        logWarn(Event.TRUSTED_PROXY_REJECTED, request, Map.of("reason", sanitizeToken(reason)));
    }

    private void logInfo(Event event, HttpServletRequest request, Map<String, Object> extra) {
        try {
            if (auditLog.isInfoEnabled()) {
                auditLog.info(formatRecord(event, "INFO", request, extra));
            }
        } catch (RuntimeException ignored) {
            recordLoggingFailure();
        }
    }

    private void logWarn(Event event, HttpServletRequest request, Map<String, Object> extra) {
        try {
            if (auditLog.isWarnEnabled()) {
                auditLog.warn(formatRecord(event, "WARN", request, extra));
            }
        } catch (RuntimeException ignored) {
            recordLoggingFailure();
        }
    }

    private void logError(Event event, HttpServletRequest request, Map<String, Object> extra) {
        try {
            if (auditLog.isErrorEnabled()) {
                auditLog.error(formatRecord(event, "ERROR", request, extra));
            }
        } catch (RuntimeException ignored) {
            recordLoggingFailure();
        }
    }

    private void recordLoggingFailure() {
        long dropped = droppedEventCount.incrementAndGet();
        long now = clock.instant().getEpochSecond();
        long previous = lastFallbackEpochSeconds.get();
        if ((previous == Long.MIN_VALUE || now - previous >= FALLBACK_THROTTLE_SECONDS)
                && lastFallbackEpochSeconds.compareAndSet(previous, now)) {
            try {
                // Emit secret-free diagnostic directly to fallback sink (never back through auditLog).
                fallbackSink.accept("{\"event\":\"AUDIT_LOG_WRITE_FAILURE\",\"droppedEvents\":" + dropped + "}");
            } catch (RuntimeException ignored) {
                // Logging failures must never break authentication or leak sensitive data.
            }
        }
    }

    String formatRecord(Event event, String severity, HttpServletRequest request, Map<String, Object> extra) {
        StringBuilder json = new StringBuilder(192);
        json.append('{');
        appendField(json, "ts", Instant.now(clock).toString(), true);
        appendField(json, "event", event.name(), false);
        appendField(json, "severity", severity, false);
        appendField(json, "method", sanitizeToken(request == null ? null : request.getMethod()), false);
        appendField(json, "path", sanitizePath(request), false);
        appendField(json, "clientRef", hashClient(request == null ? null : request.getRemoteAddr()), false);
        if (extra != null) {
            for (Map.Entry<String, Object> entry : extra.entrySet()) {
                Object val = entry.getValue();
                if (val instanceof Number || val instanceof Boolean) {
                    json.append(",\"").append(sanitizeToken(entry.getKey())).append("\":").append(val);
                } else {
                    appendField(json, sanitizeToken(entry.getKey()),
                            val == null ? "unknown" : sanitizeToken(String.valueOf(val)), false);
                }
            }
        }
        json.append('}');
        return json.toString();
    }

    private static void appendField(StringBuilder json, String key, String value, boolean first) {
        if (!first) {
            json.append(',');
        }
        json.append('"').append(key).append("\":\"");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"' || ch == '\\') {
                json.append('\\').append(ch);
            } else if (ch >= 0x20 && ch != 0x7F) {
                json.append(ch);
            }
        }
        json.append('"');
    }

    private String hashClient(String remoteAddr) {
        String normalized = AuthRateLimitFilter.normalizeClientKey(remoteAddr);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(clientHashSalt);
            digest.update(normalized.getBytes(StandardCharsets.UTF_8));
            byte[] hash = digest.digest();
            return "ip_" + HexFormat.of().formatHex(hash, 0, 6);
        } catch (NoSuchAlgorithmException impossible) {
            return "ip_unavailable";
        }
    }

    private static String formatUserRef(Long userId) {
        return userId == null ? "u_unknown" : "u_" + userId;
    }

    private static String sanitizePath(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        String raw = (servletPath != null && !servletPath.isEmpty())
                ? (pathInfo == null ? servletPath : servletPath + pathInfo)
                : request.getRequestURI();
        return sanitizeToken(raw);
    }

    static String sanitizeToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        StringBuilder clean = new StringBuilder(Math.min(raw.length(), MAX_SAFE_TOKEN_LEN));
        for (int i = 0; i < raw.length() && clean.length() < MAX_SAFE_TOKEN_LEN; i++) {
            char ch = raw.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '/' || ch == '_' || ch == '-' || ch == '.' || ch == ':') {
                clean.append(ch);
            } else {
                clean.append('_');
            }
        }
        return clean.isEmpty() ? "unknown" : clean.toString();
    }
}
