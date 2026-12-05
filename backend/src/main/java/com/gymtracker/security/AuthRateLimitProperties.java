package com.gymtracker.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configurable server-side rate limits for public authentication endpoints.
 *
 * <p>Note: The default in-memory implementation stores counters per JVM instance,
 * resets on restart, and is not sufficient as the sole control in multi-instance deployments.
 */
@ConfigurationProperties(prefix = "gym.security.rate-limit")
public class AuthRateLimitProperties {

    private boolean enabled = true;
    private int maxEntriesPerEndpoint = 10_000;
    private EndpointPolicy login = new EndpointPolicy(10, Duration.ofSeconds(60));
    private EndpointPolicy register = new EndpointPolicy(5, Duration.ofMinutes(15));
    private EndpointPolicy csrf = new EndpointPolicy(60, Duration.ofSeconds(60));

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxEntriesPerEndpoint() {
        return maxEntriesPerEndpoint;
    }

    public void setMaxEntriesPerEndpoint(int maxEntriesPerEndpoint) {
        this.maxEntriesPerEndpoint = maxEntriesPerEndpoint;
    }

    public EndpointPolicy getLogin() {
        return login;
    }

    public void setLogin(EndpointPolicy login) {
        this.login = login;
    }

    public EndpointPolicy getRegister() {
        return register;
    }

    public void setRegister(EndpointPolicy register) {
        this.register = register;
    }

    public EndpointPolicy getCsrf() {
        return csrf;
    }

    public void setCsrf(EndpointPolicy csrf) {
        this.csrf = csrf;
    }

    public void validate() {
        if (maxEntriesPerEndpoint < 1 || maxEntriesPerEndpoint > 100_000) {
            throw new IllegalStateException(
                    "gym.security.rate-limit.max-entries-per-endpoint must be between 1 and 100000.");
        }
        validatePolicy("login", login);
        validatePolicy("register", register);
        validatePolicy("csrf", csrf);
    }

    private static void validatePolicy(String name, EndpointPolicy policy) {
        if (policy == null) {
            throw new IllegalStateException("Missing rate-limit policy for " + name + ".");
        }
        if (policy.getMaxRequests() < 1 || policy.getMaxRequests() > 10_000) {
            throw new IllegalStateException(
                    "gym.security.rate-limit." + name + ".max-requests must be between 1 and 10000.");
        }
        if (policy.getWindow() == null || policy.getWindow().isZero() || policy.getWindow().isNegative()
                || policy.getWindow().compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalStateException(
                    "gym.security.rate-limit." + name + ".window must be > 0 and <= 24h.");
        }
    }

    public static class EndpointPolicy {
        private int maxRequests;
        private Duration window;

        public EndpointPolicy() {
        }

        public EndpointPolicy(int maxRequests, Duration window) {
            this.maxRequests = maxRequests;
            this.window = window;
        }

        public int getMaxRequests() {
            return maxRequests;
        }

        public void setMaxRequests(int maxRequests) {
            this.maxRequests = maxRequests;
        }

        public Duration getWindow() {
            return window;
        }

        public void setWindow(Duration window) {
            this.window = window;
        }
    }
}
