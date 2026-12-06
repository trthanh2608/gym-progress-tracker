package com.gymtracker.security;

import com.gymtracker.config.SecurityConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Enforces explicit reverse-proxy trust boundaries, prevents spoofed forwarding headers
 * from altering client identity or scheme, and validates Host / X-Forwarded-Host headers.
 */
public class TrustedProxyFilter extends OncePerRequestFilter {

    public static final String PROXY_SECRET_HEADER = "X-Proxy-Secret";
    private static final String DUPLICATE_HEADER = "\u0000DUPLICATE";

    private final TrustedProxyProperties.ValidatedConfig config;
    private final SecurityAuditLogger auditLogger;

    public TrustedProxyFilter(TrustedProxyProperties.ValidatedConfig config) {
        this(config, new SecurityAuditLogger());
    }

    public TrustedProxyFilter(TrustedProxyProperties.ValidatedConfig config, SecurityAuditLogger auditLogger) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger must not be null");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String hostHeader = singleHeaderOrInvalid(request, "Host");
        if (DUPLICATE_HEADER.equals(hostHeader) || !validateHostHeaderIfRestricted(hostHeader)) {
            auditLogger.trustedProxyRejected(request, "invalid_host");
            writeError(response, 400, "Invalid host header");
            return;
        }

        if (config.mode() == TrustedProxyProperties.Mode.DIRECT) {
            // Never honor X-Forwarded-* or Forwarded headers in direct mode.
            filterChain.doFilter(request, response);
            return;
        }

        String peerIp = TrustedProxyProperties.parseIpLiteral(request.getRemoteAddr());
        boolean trustedPeer = peerIp != null && config.trustedProxies().contains(peerIp) && secretMatches(request);

        if (!trustedPeer) {
            if (config.requireTrustedProxy()) {
                auditLogger.trustedProxyRejected(request, "untrusted_peer");
                writeError(response, 403, "Direct backend access is not allowed");
                return;
            }
            // Untrusted direct caller: ignore all forwarding headers.
            filterChain.doFilter(request, response);
            return;
        }

        String protoHeader = singleHeaderOrInvalid(request, "X-Forwarded-Proto");
        if (protoHeader == null || DUPLICATE_HEADER.equals(protoHeader)
                || !config.trustedProto().equals(protoHeader.strip().toLowerCase(Locale.ROOT))) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_proto");
            writeError(response, 400, "Invalid forwarded protocol");
            return;
        }

        String rawForwardedHost = singleHeaderOrInvalid(request, "X-Forwarded-Host");
        if (DUPLICATE_HEADER.equals(rawForwardedHost)) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_host");
            writeError(response, 400, "Invalid forwarded host");
            return;
        }
        ParsedHost forwardedHost = parseHostHeader(rawForwardedHost);
        if (forwardedHost == null || !config.allowedHosts().contains(forwardedHost.host())) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_host");
            writeError(response, 400, "Invalid forwarded host");
            return;
        }

        String rawForwardedPort = singleHeaderOrInvalid(request, "X-Forwarded-Port");
        if (DUPLICATE_HEADER.equals(rawForwardedPort)) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_port");
            writeError(response, 400, "Invalid forwarded port");
            return;
        }
        int forwardedPort = resolveForwardedPort(rawForwardedPort,
                forwardedHost.port(), config.trustedProto());
        if (forwardedPort < 1 || forwardedPort > 65535) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_port");
            writeError(response, 400, "Invalid forwarded port");
            return;
        }

        String clientIp = resolveClientIp(request);
        if (clientIp == null) {
            auditLogger.trustedProxyRejected(request, "invalid_forwarded_for");
            writeError(response, 400, "Invalid forwarded client address");
            return;
        }

        HttpServletRequest wrapped = new VerifiedProxyRequestWrapper(
                request, clientIp, config.trustedProto(), forwardedHost.host(), forwardedPort);
        filterChain.doFilter(wrapped, response);
    }

    private boolean secretMatches(HttpServletRequest request) {
        if (config.sharedSecret().isEmpty()) {
            return true;
        }
        String supplied = singleHeaderOrInvalid(request, PROXY_SECRET_HEADER);
        if (supplied == null || supplied.isEmpty() || DUPLICATE_HEADER.equals(supplied)) {
            return false;
        }
        return MessageDigest.isEqual(
                config.sharedSecret().getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    private static String singleHeaderOrInvalid(HttpServletRequest request, String name) {
        Enumeration<String> headers = request.getHeaders(name);
        if (headers == null || !headers.hasMoreElements()) {
            return null;
        }
        String value = headers.nextElement();
        if (headers.hasMoreElements()) {
            return DUPLICATE_HEADER;
        }
        return value;
    }

    private boolean validateHostHeaderIfRestricted(String rawHost) {
        if (config.allowedHosts().isEmpty()) {
            return true;
        }
        ParsedHost host = parseHostHeader(rawHost);
        return host != null && config.allowedHosts().contains(host.host());
    }

    /**
     * Walks all X-Forwarded-For header values from right to left (closest hop first),
     * skipping known trusted proxies so prepended client-spoofed addresses cannot override
     * the real client IP.
     */
    private String resolveClientIp(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders("X-Forwarded-For");
        if (headers == null || !headers.hasMoreElements()) {
            return null;
        }
        List<String> entries = new ArrayList<>();
        while (headers.hasMoreElements()) {
            String header = headers.nextElement();
            if (header == null || header.isBlank()) {
                return null;
            }
            for (String part : header.split(",", -1)) {
                entries.add(part);
                if (entries.size() > 16) {
                    return null;
                }
            }
        }
        if (entries.isEmpty()) {
            return null;
        }
        String firstValid = null;
        for (int i = entries.size() - 1; i >= 0; i--) {
            String ip = TrustedProxyProperties.parseIpLiteral(entries.get(i));
            if (ip == null) {
                return null;
            }
            if (firstValid == null) {
                firstValid = ip;
            }
            if (!config.trustedProxies().contains(ip)) {
                return ip;
            }
        }
        // All hops were trusted proxy/loopback addresses (e.g., loopback client in local rehearsal).
        return firstValid;
    }

    private static int resolveForwardedPort(String rawPort, int hostPort, String proto) {
        if (rawPort != null && !rawPort.isBlank()) {
            String trimmed = rawPort.strip();
            if (!trimmed.matches("^\\d{1,5}$")) {
                return -1;
            }
            return Integer.parseInt(trimmed);
        }
        if (hostPort > 0) {
            return hostPort;
        }
        return "https".equals(proto) ? 443 : 80;
    }

    private static ParsedHost parseHostHeader(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        if (value.length() > 260 || value.contains(",") || value.contains("@")
                || value.contains("/") || value.contains("\\") || value.chars().anyMatch(Character::isWhitespace)) {
            return null;
        }

        String host;
        int port = -1;
        if (value.startsWith("[")) {
            int endBracket = value.indexOf(']');
            if (endBracket < 2) {
                return null;
            }
            host = value.substring(0, endBracket + 1).toLowerCase(Locale.ROOT);
            if (endBracket + 1 < value.length()) {
                if (value.charAt(endBracket + 1) != ':') {
                    return null;
                }
                port = parsePort(value.substring(endBracket + 2));
                if (port < 1) {
                    return null;
                }
            }
        } else {
            int colon = value.indexOf(':');
            if (colon >= 0) {
                if (value.indexOf(':', colon + 1) >= 0) {
                    return null;
                }
                host = value.substring(0, colon).toLowerCase(Locale.ROOT);
                port = parsePort(value.substring(colon + 1));
                if (port < 1) {
                    return null;
                }
            } else {
                host = value.toLowerCase(Locale.ROOT);
            }
        }

        if (!TrustedProxyProperties.isValidHostLiteral(host)) {
            return null;
        }
        return new ParsedHost(host, port);
    }

    private static int parsePort(String portText) {
        if (!portText.matches("^\\d{1,5}$")) {
            return -1;
        }
        int parsed = Integer.parseInt(portText);
        return (parsed >= 1 && parsed <= 65535) ? parsed : -1;
    }

    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", SecurityConfig.PERMISSIONS_POLICY);
        response.setHeader("Content-Security-Policy", SecurityConfig.API_CONTENT_SECURITY_POLICY);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message
                + "\",\"error\":\"" + message + "\"}");
    }

    private record ParsedHost(String host, int port) {
    }

    private static final class VerifiedProxyRequestWrapper extends HttpServletRequestWrapper {
        private final String clientIp;
        private final String scheme;
        private final String serverName;
        private final int serverPort;

        VerifiedProxyRequestWrapper(HttpServletRequest request, String clientIp, String scheme,
                                    String serverName, int serverPort) {
            super(request);
            this.clientIp = clientIp;
            this.scheme = scheme;
            this.serverName = serverName;
            this.serverPort = serverPort;
        }

        @Override
        public String getRemoteAddr() {
            return clientIp;
        }

        @Override
        public String getRemoteHost() {
            return clientIp;
        }

        @Override
        public String getScheme() {
            return scheme;
        }

        @Override
        public boolean isSecure() {
            return "https".equals(scheme);
        }

        @Override
        public String getServerName() {
            return serverName;
        }

        @Override
        public int getServerPort() {
            return serverPort;
        }

        @Override
        public StringBuffer getRequestURL() {
            StringBuffer url = new StringBuffer();
            url.append(scheme).append("://").append(serverName);
            boolean defaultPort = ("http".equals(scheme) && serverPort == 80)
                    || ("https".equals(scheme) && serverPort == 443);
            if (!defaultPort) {
                url.append(':').append(serverPort);
            }
            url.append(getRequestURI());
            return url;
        }
    }
}
