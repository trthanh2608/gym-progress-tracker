package com.gymtracker.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryAuthRateLimiterTest {

    @Test
    void enforcesSlidingWindowAndRecoversDeterministicallyWhenClockAdvances() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuthRateLimitProperties props = properties(3, Duration.ofSeconds(60), 2, Duration.ofSeconds(300), 5, Duration.ofSeconds(60), 100);
        InMemoryAuthRateLimiter limiter = new InMemoryAuthRateLimiter(props, clock);

        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10").allowed());
        clock.advance(Duration.ofSeconds(10));
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10").allowed());
        clock.advance(Duration.ofSeconds(10));
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10").allowed());

        // 4th attempt at t=20s is blocked; oldest entry at t=0s expires at t=60s -> retryAfter = 40s.
        AuthRateLimiter.Decision blocked = limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10");
        assertFalse(blocked.allowed());
        assertEquals(40L, blocked.retryAfterSeconds());

        // Advance to t=59s -> still blocked (1s left).
        clock.advance(Duration.ofSeconds(39));
        AuthRateLimiter.Decision stillBlocked = limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10");
        assertFalse(stillBlocked.allowed());
        assertEquals(1L, stillBlocked.retryAfterSeconds());

        // Advance to t=60s -> oldest slot expires and 1 request succeeds again.
        clock.advance(Duration.ofSeconds(1));
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10").allowed());
        assertFalse(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.10").allowed());
    }

    @Test
    void isolatesEndpointsAndDistinctClients() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuthRateLimitProperties props = properties(2, Duration.ofSeconds(60), 1, Duration.ofSeconds(60), 2, Duration.ofSeconds(60), 100);
        InMemoryAuthRateLimiter limiter = new InMemoryAuthRateLimiter(props, clock);

        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.1").allowed());
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.1").allowed());
        assertFalse(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.1").allowed());

        // Different legitimate client is unaffected.
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.2").allowed());
        // Independent registration and CSRF buckets for the same client are unaffected.
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.REGISTER, "203.0.113.1").allowed());
        assertFalse(limiter.tryAcquire(AuthRateLimiter.Endpoint.REGISTER, "203.0.113.1").allowed());
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.CSRF, "203.0.113.1").allowed());
    }

    @Test
    void evictsExpiredCountersAndEnforcesBoundedMemoryCapacity() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuthRateLimitProperties props = properties(2, Duration.ofSeconds(30), 2, Duration.ofSeconds(30), 2, Duration.ofSeconds(30), 3);
        InMemoryAuthRateLimiter limiter = new InMemoryAuthRateLimiter(props, clock);

        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "198.51.100.1").allowed());
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "198.51.100.2").allowed());
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "198.51.100.3").allowed());
        assertEquals(3, limiter.trackedKeyCount(AuthRateLimiter.Endpoint.LOGIN));

        // Adding a 4th distinct key evicts the oldest entry, preserving maxEntries bound.
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "198.51.100.4").allowed());
        assertEquals(3, limiter.trackedKeyCount(AuthRateLimiter.Endpoint.LOGIN));

        // After window elapses, expired entries are automatically pruned.
        clock.advance(Duration.ofSeconds(31));
        assertTrue(limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "198.51.100.5").allowed());
        assertEquals(1, limiter.trackedKeyCount(AuthRateLimiter.Endpoint.LOGIN));
    }

    @Test
    void concurrentRequestsCannotBypassTheConfiguredLimit() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        int maxRequests = 5;
        int totalThreads = 32;
        AuthRateLimitProperties props = properties(maxRequests, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 100);
        InMemoryAuthRateLimiter limiter = new InMemoryAuthRateLimiter(props, clock);

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < totalThreads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    AuthRateLimiter.Decision decision = limiter.tryAcquire(AuthRateLimiter.Endpoint.LOGIN, "203.0.113.55");
                    if (decision.allowed()) {
                        allowed.incrementAndGet();
                    } else {
                        assertTrue(decision.retryAfterSeconds() >= 1);
                        rejected.incrementAndGet();
                    }
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(maxRequests, allowed.get(), "Exactly maxRequests concurrent callers may pass");
        assertEquals(totalThreads - maxRequests, rejected.get());
    }

    @Test
    void rejectsUnsafeZeroOrNegativeConfiguration() {
        AuthRateLimitProperties badMax = properties(0, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 100);
        assertThrows(IllegalStateException.class, () -> new InMemoryAuthRateLimiter(badMax, Clock.systemUTC()));

        AuthRateLimitProperties badWindow = properties(5, Duration.ZERO, 5, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 100);
        assertThrows(IllegalStateException.class, () -> new InMemoryAuthRateLimiter(badWindow, Clock.systemUTC()));

        AuthRateLimitProperties badEntries = properties(5, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 5, Duration.ofSeconds(60), 0);
        assertThrows(IllegalStateException.class, () -> new InMemoryAuthRateLimiter(badEntries, Clock.systemUTC()));
    }

    private static AuthRateLimitProperties properties(int loginMax, Duration loginWindow,
                                                      int registerMax, Duration registerWindow,
                                                      int csrfMax, Duration csrfWindow,
                                                      int maxEntries) {
        AuthRateLimitProperties props = new AuthRateLimitProperties();
        props.setEnabled(true);
        props.setMaxEntriesPerEndpoint(maxEntries);
        props.setLogin(new AuthRateLimitProperties.EndpointPolicy(loginMax, loginWindow));
        props.setRegister(new AuthRateLimitProperties.EndpointPolicy(registerMax, registerWindow));
        props.setCsrf(new AuthRateLimitProperties.EndpointPolicy(csrfMax, csrfWindow));
        return props;
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advance(Duration duration) {
            current.updateAndGet(instant -> instant.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
