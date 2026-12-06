package com.gymtracker.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

/**
 * Enforces server-side rate limits on public authentication endpoints before controller execution.
 *
 * <p>Runs after {@code CsrfFilter} so forged cross-site POSTs without a valid CSRF token are rejected
 * with 403 before consuming a client's login or registration rate-limit budget, while GET /api/auth/csrf
 * is limited before an anonymous HttpSession can be created.
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final String GENERIC_429_MESSAGE = "Too many requests. Please try again later.";

    private final AuthRateLimiter rateLimiter;
    private final SecurityAuditLogger auditLogger;

    public AuthRateLimitFilter(AuthRateLimiter rateLimiter) {
        this(rateLimiter, new SecurityAuditLogger());
    }

    public AuthRateLimitFilter(AuthRateLimiter rateLimiter, SecurityAuditLogger auditLogger) {
        this.rateLimiter = Objects.requireNonNull(rateLimiter, "rateLimiter must not be null");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger must not be null");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        AuthRateLimiter.Endpoint endpoint = resolveEndpoint(request);
        if (endpoint == null) {
            filterChain.doFilter(request, response);
            return;
        }

        // Only use request.getRemoteAddr(); TrustedProxyFilter updates it strictly for verified proxy hops.
        String clientKey = normalizeClientKey(request.getRemoteAddr());
        AuthRateLimiter.Decision decision = rateLimiter.tryAcquire(endpoint, clientKey);
        if (!decision.allowed()) {
            auditLogger.rateLimitExceeded(request, endpoint.label(), decision.retryAfterSeconds());
            writeRateLimitResponse(response, decision.retryAfterSeconds());
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static AuthRateLimiter.Endpoint resolveEndpoint(HttpServletRequest request) {
        String method = request.getMethod();
        String path = normalizedPath(request);
        if ("POST".equals(method)) {
            if ("/api/auth/login".equals(path)) {
                return AuthRateLimiter.Endpoint.LOGIN;
            }
            if ("/api/auth/register".equals(path)) {
                return AuthRateLimiter.Endpoint.REGISTER;
            }
        } else if ("GET".equals(method) && "/api/auth/csrf".equals(path)) {
            return AuthRateLimiter.Endpoint.CSRF;
        }
        return null;
    }

    private static String normalizedPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        if (servletPath != null && !servletPath.isEmpty()) {
            return pathInfo == null ? servletPath : servletPath + pathInfo;
        }
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    static String normalizeClientKey(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "unknown";
        }
        String trimmed = remoteAddr.strip();
        // Normalize IPv6 loopback and IPv4-mapped IPv6 loopback to a single canonical key.
        if ("::1".equals(trimmed) || "0:0:0:0:0:0:0:1".equals(trimmed)
                || "::ffff:127.0.0.1".equalsIgnoreCase(trimmed)
                || "0:0:0:0:0:ffff:127.0.0.1".equalsIgnoreCase(trimmed)) {
            return "127.0.0.1";
        }
        if (trimmed.regionMatches(true, 0, "::ffff:", 0, 7)) {
            return trimmed.substring(7);
        }
        return trimmed;
    }

    private static void writeRateLimitResponse(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":429,\"message\":\"" + GENERIC_429_MESSAGE
                + "\",\"error\":\"" + GENERIC_429_MESSAGE
                + "\",\"retryAfterSeconds\":" + retryAfterSeconds + "}");
    }
}
