package com.gymtracker.security;

/**
 * Per-endpoint server-side authentication rate limiter.
 */
public interface AuthRateLimiter {

    enum Endpoint {
        LOGIN("login"),
        REGISTER("register"),
        CSRF("csrf");

        private final String label;

        Endpoint(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    record Decision(boolean allowed, long retryAfterSeconds) {
        public static Decision permit() {
            return new Decision(true, 0);
        }

        public static Decision reject(long retryAfterSeconds) {
            return new Decision(false, Math.max(1L, retryAfterSeconds));
        }
    }

    Decision tryAcquire(Endpoint endpoint, String clientKey);

    void clear();
}
