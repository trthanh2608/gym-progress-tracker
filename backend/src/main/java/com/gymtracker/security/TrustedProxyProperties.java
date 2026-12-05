package com.gymtracker.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Explicit, fail-closed reverse-proxy trust configuration.
 *
 * <p>By default ({@link Mode#DIRECT}), all client-supplied forwarding headers are ignored.
 * {@link Mode#TRUSTED_PROXY} requires an explicit list of trusted proxy IP literals and
 * allowed hostnames, and fails startup if either is missing or unsafe.
 */
@ConfigurationProperties(prefix = "gym.security.proxy")
public class TrustedProxyProperties {

    private static final Pattern IPV4_LITERAL = Pattern.compile(
            "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
    private static final Pattern IPV6_LITERAL = Pattern.compile("^[0-9a-fA-F:]+(?:%\\w+)?$");
    private static final Pattern HOSTNAME_LITERAL = Pattern.compile(
            "^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$");

    public enum Mode {
        DIRECT,
        TRUSTED_PROXY
    }

    private Mode mode = Mode.DIRECT;
    private List<String> trustedProxies = new ArrayList<>();
    private List<String> allowedHosts = new ArrayList<>();
    private boolean requireTrustedProxy = false;
    private String sharedSecret = "";
    private String trustedProto = "https";

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public List<String> getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies == null ? new ArrayList<>() : new ArrayList<>(trustedProxies);
    }

    public List<String> getAllowedHosts() {
        return allowedHosts;
    }

    public void setAllowedHosts(List<String> allowedHosts) {
        this.allowedHosts = allowedHosts == null ? new ArrayList<>() : new ArrayList<>(allowedHosts);
    }

    public boolean isRequireTrustedProxy() {
        return requireTrustedProxy;
    }

    public void setRequireTrustedProxy(boolean requireTrustedProxy) {
        this.requireTrustedProxy = requireTrustedProxy;
    }

    public String getSharedSecret() {
        return sharedSecret;
    }

    public void setSharedSecret(String sharedSecret) {
        this.sharedSecret = sharedSecret == null ? "" : sharedSecret;
    }

    public String getTrustedProto() {
        return trustedProto;
    }

    public void setTrustedProto(String trustedProto) {
        this.trustedProto = trustedProto;
    }

    public ValidatedConfig validateAndResolve() {
        if (mode == null) {
            throw new IllegalStateException("gym.security.proxy.mode must not be null.");
        }

        Set<String> resolvedHosts = resolveAllowedHosts();
        if (mode == Mode.DIRECT) {
            if (requireTrustedProxy) {
                throw new IllegalStateException(
                        "gym.security.proxy.require-trusted-proxy requires gym.security.proxy.mode=trusted-proxy.");
            }
            if (!sharedSecret.isEmpty()) {
                throw new IllegalStateException(
                        "gym.security.proxy.shared-secret requires gym.security.proxy.mode=trusted-proxy.");
            }
            return new ValidatedConfig(Mode.DIRECT, Set.of(), resolvedHosts, false, "", "https");
        }

        if (trustedProxies.isEmpty()) {
            throw new IllegalStateException(
                    "Trusted proxy mode requires at least one explicit IP in gym.security.proxy.trusted-proxies.");
        }
        Set<String> resolvedProxies = new LinkedHashSet<>();
        for (String raw : trustedProxies) {
            String canonical = parseIpLiteral(raw);
            if (canonical == null || "0.0.0.0".equals(canonical) || "::".equals(canonical)) {
                throw new IllegalStateException(
                        "Invalid or wildcard IP in gym.security.proxy.trusted-proxies.");
            }
            resolvedProxies.add(canonical);
        }

        if (resolvedHosts.isEmpty()) {
            throw new IllegalStateException(
                    "Trusted proxy mode requires at least one explicit host in gym.security.proxy.allowed-hosts.");
        }

        String proto = trustedProto == null ? "" : trustedProto.strip().toLowerCase(Locale.ROOT);
        if (!"https".equals(proto) && !"http".equals(proto)) {
            throw new IllegalStateException("gym.security.proxy.trusted-proto must be 'https' or 'http'.");
        }

        if (!sharedSecret.isEmpty() && sharedSecret.length() < 16) {
            throw new IllegalStateException(
                    "gym.security.proxy.shared-secret must be at least 16 characters when configured.");
        }

        return new ValidatedConfig(
                Mode.TRUSTED_PROXY,
                Set.copyOf(resolvedProxies),
                Set.copyOf(resolvedHosts),
                requireTrustedProxy,
                sharedSecret,
                proto);
    }

    private Set<String> resolveAllowedHosts() {
        Set<String> resolved = new LinkedHashSet<>();
        for (String raw : allowedHosts) {
            if (raw == null || raw.isBlank()) {
                throw new IllegalStateException("Blank entry in gym.security.proxy.allowed-hosts.");
            }
            String host = raw.strip().toLowerCase(Locale.ROOT);
            if (!isValidHostLiteral(host)) {
                throw new IllegalStateException("Invalid or wildcard host in gym.security.proxy.allowed-hosts.");
            }
            resolved.add(host);
        }
        return resolved;
    }

    public static boolean isValidHostLiteral(String host) {
        if (host == null || host.isEmpty() || host.length() > 253 || host.contains("*")) {
            return false;
        }
        if (IPV4_LITERAL.matcher(host).matches()) {
            return true;
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return parseIpLiteral(host.substring(1, host.length() - 1)) != null;
        }
        return HOSTNAME_LITERAL.matcher(host).matches();
    }

    /**
     * Parses an IPv4 or IPv6 literal strictly without performing DNS lookups.
     */
    public static String parseIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String candidate = raw.strip();
        if (candidate.isEmpty() || candidate.length() > 64) {
            return null;
        }
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
        }
        boolean ipv4 = IPV4_LITERAL.matcher(candidate).matches();
        boolean ipv6 = !ipv4 && candidate.contains(":") && IPV6_LITERAL.matcher(candidate).matches();
        if (!ipv4 && !ipv6) {
            return null;
        }
        try {
            InetAddress address = InetAddress.getByName(candidate);
            String hostAddress = address.getHostAddress();
            if ("0:0:0:0:0:0:0:1".equals(hostAddress) || "::1".equals(hostAddress)) {
                return "::1";
            }
            if ("0:0:0:0:0:0:0:0".equals(hostAddress)) {
                return "::";
            }
            return hostAddress;
        } catch (UnknownHostException ignored) {
            return null;
        }
    }

    public record ValidatedConfig(
            Mode mode,
            Set<String> trustedProxies,
            Set<String> allowedHosts,
            boolean requireTrustedProxy,
            String sharedSecret,
            String trustedProto) {
    }
}
