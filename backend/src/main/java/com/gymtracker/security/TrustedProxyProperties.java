package com.gymtracker.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Explicit, fail-closed reverse-proxy trust configuration.
 *
 * <p>By default ({@link Mode#DIRECT}), all client-supplied forwarding headers are ignored.
 * {@link Mode#TRUSTED_PROXY} requires an explicit list of trusted proxy IP/CIDR entries and
 * allowed hostnames, and fails startup if either is missing or unsafe.
 */
@ConfigurationProperties(prefix = "gym.security.proxy")
public class TrustedProxyProperties {

    private static final Pattern IPV4_LITERAL = Pattern.compile(
            "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
    private static final Pattern IPV6_LITERAL = Pattern.compile("^[0-9a-fA-F:]+$");
    private static final Pattern IPV6_MAPPED_IPV4_LITERAL = Pattern.compile(
            "^[0-9a-fA-F:]+:(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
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
            return new ValidatedConfig(Mode.DIRECT, Set.of(), List.of(), resolvedHosts, false, "", "https");
        }

        if (trustedProxies.isEmpty()) {
            throw new IllegalStateException(
                    "Trusted proxy mode requires at least one explicit IP or CIDR in gym.security.proxy.trusted-proxies.");
        }
        Set<String> resolvedProxies = new LinkedHashSet<>();
        List<ProxyNetwork> resolvedNetworks = new ArrayList<>();
        for (String raw : trustedProxies) {
            ProxyNetwork network = ProxyNetwork.parse(raw);
            if (network == null) {
                throw new IllegalStateException(
                        "Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.");
            }
            if (resolvedProxies.add(network.canonical())) {
                resolvedNetworks.add(network);
            }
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
                List.copyOf(resolvedNetworks),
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
     * Parses an IPv4 or IPv6 literal (including IPv4-mapped IPv6 addresses) strictly without performing DNS lookups.
     */
    public static String parseIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String candidate = raw.strip();
        if (candidate.isEmpty() || candidate.length() > 64
                || candidate.chars().anyMatch(Character::isWhitespace)
                || candidate.contains("%")) {
            return null;
        }
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
            if (candidate.isEmpty()) {
                return null;
            }
        }
        boolean ipv4 = IPV4_LITERAL.matcher(candidate).matches();
        boolean ipv6Mapped = !ipv4 && candidate.contains(":")
                && IPV6_MAPPED_IPV4_LITERAL.matcher(candidate).matches();
        boolean ipv6 = !ipv4 && !ipv6Mapped && candidate.contains(":")
                && IPV6_LITERAL.matcher(candidate).matches();
        if (!ipv4 && !ipv6Mapped && !ipv6) {
            return null;
        }
        try {
            InetAddress address = InetAddress.getByName(candidate);
            if (ipv6Mapped && !(address instanceof Inet4Address)) {
                return null;
            }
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

    public static final class ProxyNetwork {

        private final String canonical;
        private final byte[] networkAddress;
        private final int prefixLength;

        public ProxyNetwork(String canonical, byte[] networkAddress, int prefixLength) {
            this.canonical = canonical;
            this.networkAddress = networkAddress.clone();
            this.prefixLength = prefixLength;
        }

        public String canonical() {
            return canonical;
        }

        public byte[] networkAddress() {
            return networkAddress.clone();
        }

        public int prefixLength() {
            return prefixLength;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof ProxyNetwork that)) {
                return false;
            }
            return prefixLength == that.prefixLength
                    && Arrays.equals(networkAddress, that.networkAddress);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(networkAddress) + prefixLength;
        }

        @Override
        public String toString() {
            return "ProxyNetwork[canonical=" + canonical + "]";
        }

        public static ProxyNetwork parse(String raw) {
            if (raw == null) {
                return null;
            }
            String candidate = raw.strip();
            if (candidate.isEmpty() || candidate.length() > 64
                    || candidate.chars().anyMatch(Character::isWhitespace)
                    || candidate.contains("%")) {
                return null;
            }
            String[] parts = candidate.split("/", -1);
            if (parts.length == 1) {
                String ip = parseIpLiteral(parts[0]);
                if (ip == null || "0.0.0.0".equals(ip) || "::".equals(ip)) {
                    return null;
                }
                byte[] address = toAddressBytes(ip);
                if (address == null || !isPermittedProxyNetwork(address, address.length * 8)) {
                    return null;
                }
                return new ProxyNetwork(ip, address, address.length * 8);
            }
            if (parts.length == 2) {
                String ip = parseIpLiteral(parts[0]);
                String prefixText = parts[1].strip();
                if (ip == null || !prefixText.matches("^\\d{1,3}$")) {
                    return null;
                }
                byte[] rawBytes = toAddressBytes(ip);
                if (rawBytes == null) {
                    return null;
                }
                int prefix = Integer.parseInt(prefixText);
                int minPrefix = rawBytes.length == 4 ? 24 : 64;
                int maxBits = rawBytes.length * 8;
                if (prefix < minPrefix || prefix > maxBits) {
                    return null;
                }
                byte[] masked = applyMask(rawBytes, prefix);
                if (!Arrays.equals(rawBytes, masked)
                        || isAllZero(masked)
                        || !isPermittedProxyNetwork(masked, prefix)) {
                    return null;
                }
                return new ProxyNetwork(ip + "/" + prefix, masked, prefix);
            }
            return null;
        }

        public boolean matches(String ipLiteral) {
            String canonicalIp = parseIpLiteral(ipLiteral);
            if (canonicalIp == null) {
                return false;
            }
            byte[] candidate = toAddressBytes(canonicalIp);
            if (candidate == null || candidate.length != networkAddress.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remBits = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (candidate[i] != networkAddress[i]) {
                    return false;
                }
            }
            if (remBits > 0) {
                int bitMask = (0xFF << (8 - remBits)) & 0xFF;
                return (candidate[fullBytes] & bitMask) == (networkAddress[fullBytes] & bitMask);
            }
            return true;
        }

        private static boolean isPermittedProxyNetwork(byte[] networkBytes, int prefix) {
            if (networkBytes.length == 4) {
                if (prefix < 24 || prefix > 32) {
                    return false;
                }
                int b0 = networkBytes[0] & 0xFF;
                int b1 = networkBytes[1] & 0xFF;
                if (b0 == 127 || b0 == 10) {
                    return true;
                }
                if (b0 == 172 && b1 >= 16 && b1 <= 31) {
                    return true;
                }
                return b0 == 192 && b1 == 168;
            }
            if (networkBytes.length == 16) {
                if (isIpv6Loopback(networkBytes)) {
                    return prefix == 128;
                }
                // Only narrow RFC4193 Unique Local Address proxy subnets (/64../128).
                return (networkBytes[0] & 0xFE) == 0xFC && prefix >= 64 && prefix <= 128;
            }
            return false;
        }

        private static boolean isIpv6Loopback(byte[] bytes) {
            for (int i = 0; i < 15; i++) {
                if (bytes[i] != 0) {
                    return false;
                }
            }
            return bytes[15] == 1;
        }

        private static byte[] toAddressBytes(String canonicalIp) {
            try {
                return InetAddress.getByName(canonicalIp).getAddress();
            } catch (UnknownHostException ignored) {
                return null;
            }
        }

        private static byte[] applyMask(byte[] raw, int prefixLength) {
            byte[] masked = new byte[raw.length];
            int fullBytes = prefixLength / 8;
            int remBits = prefixLength % 8;
            System.arraycopy(raw, 0, masked, 0, fullBytes);
            if (remBits > 0) {
                int bitMask = (0xFF << (8 - remBits)) & 0xFF;
                masked[fullBytes] = (byte) (raw[fullBytes] & bitMask);
            }
            return masked;
        }

        private static boolean isAllZero(byte[] bytes) {
            for (byte b : bytes) {
                if (b != 0) {
                    return false;
                }
            }
            return true;
        }
    }

    public record ValidatedConfig(
            Mode mode,
            Set<String> trustedProxies,
            List<ProxyNetwork> trustedProxyNetworks,
            Set<String> allowedHosts,
            boolean requireTrustedProxy,
            String sharedSecret,
            String trustedProto) {

        public boolean isTrustedProxy(String ipLiteral) {
            if (ipLiteral == null || trustedProxyNetworks.isEmpty()) {
                return false;
            }
            for (ProxyNetwork network : trustedProxyNetworks) {
                if (network.matches(ipLiteral)) {
                    return true;
                }
            }
            return false;
        }
    }
}
