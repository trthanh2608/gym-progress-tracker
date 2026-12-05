package com.gymtracker.security;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, bounded-memory sliding-window in-memory rate limiter with independent storage per endpoint.
 *
 * <p>Limitations:
 * <ul>
 *   <li>State is held per JVM instance only and resets on process restart.</li>
 *   <li>Unsuitable as the sole rate-limiting control in multi-instance or horizontally scaled deployments.</li>
 * </ul>
 */
public class InMemoryAuthRateLimiter implements AuthRateLimiter {

    private final boolean enabled;
    private final Clock clock;
    private final EnumMap<Endpoint, EndpointLimiter> limiters;

    public InMemoryAuthRateLimiter(AuthRateLimitProperties properties, Clock clock) {
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        properties.validate();
        this.enabled = properties.isEnabled();
        this.clock = clock;
        this.limiters = new EnumMap<>(Endpoint.class);
        int maxEntries = properties.getMaxEntriesPerEndpoint();
        limiters.put(Endpoint.LOGIN, new EndpointLimiter(
                properties.getLogin().getMaxRequests(),
                properties.getLogin().getWindow().toMillis(),
                maxEntries));
        limiters.put(Endpoint.REGISTER, new EndpointLimiter(
                properties.getRegister().getMaxRequests(),
                properties.getRegister().getWindow().toMillis(),
                maxEntries));
        limiters.put(Endpoint.CSRF, new EndpointLimiter(
                properties.getCsrf().getMaxRequests(),
                properties.getCsrf().getWindow().toMillis(),
                maxEntries));
    }

    @Override
    public Decision tryAcquire(Endpoint endpoint, String clientKey) {
        if (!enabled) {
            return Decision.permit();
        }
        Objects.requireNonNull(endpoint, "endpoint must not be null");
        String normalizedKey = (clientKey == null || clientKey.isBlank()) ? "unknown" : clientKey;
        return limiters.get(endpoint).tryAcquire(normalizedKey, clock.millis());
    }

    @Override
    public void clear() {
        for (EndpointLimiter limiter : limiters.values()) {
            limiter.clear();
        }
    }

    int trackedKeyCount(Endpoint endpoint) {
        return limiters.get(endpoint).size();
    }

    private static final class EndpointLimiter {
        private final int maxRequests;
        private final long windowMillis;
        private final int maxEntries;
        private final ReentrantLock lock = new ReentrantLock();
        private final LinkedHashMap<String, SlidingWindow> windows = new LinkedHashMap<>(64, 0.75f, true);

        EndpointLimiter(int maxRequests, long windowMillis, int maxEntries) {
            this.maxRequests = maxRequests;
            this.windowMillis = windowMillis;
            this.maxEntries = maxEntries;
        }

        Decision tryAcquire(String key, long nowMillis) {
            lock.lock();
            try {
                evictExpiredFromHead(nowMillis);

                SlidingWindow window = windows.get(key);
                if (window == null) {
                    if (windows.size() >= maxEntries) {
                        evictOldestEntry();
                    }
                    window = new SlidingWindow(maxRequests);
                    windows.put(key, window);
                }

                window.lastSeenMillis = nowMillis;
                return window.tryRecord(nowMillis, windowMillis);
            } finally {
                lock.unlock();
            }
        }

        void clear() {
            lock.lock();
            try {
                windows.clear();
            } finally {
                lock.unlock();
            }
        }

        int size() {
            lock.lock();
            try {
                return windows.size();
            } finally {
                lock.unlock();
            }
        }

        private void evictExpiredFromHead(long nowMillis) {
            // Access-ordered map keeps least-recently-seen entries at the head,
            // so expired entries can be removed in O(1) amortized time.
            Iterator<Map.Entry<String, SlidingWindow>> iterator = windows.entrySet().iterator();
            while (iterator.hasNext()) {
                SlidingWindow oldest = iterator.next().getValue();
                if (oldest.isExpired(nowMillis, windowMillis)) {
                    iterator.remove();
                } else {
                    break;
                }
            }
        }

        private void evictOldestEntry() {
            Iterator<Map.Entry<String, SlidingWindow>> iterator = windows.entrySet().iterator();
            if (iterator.hasNext()) {
                iterator.next();
                iterator.remove();
            }
        }
    }

    private static final class SlidingWindow {
        private final long[] timestamps;
        private int head = 0;
        private int count = 0;
        private long lastSeenMillis = Long.MIN_VALUE;

        SlidingWindow(int maxRequests) {
            this.timestamps = new long[maxRequests];
        }

        Decision tryRecord(long nowMillis, long windowMillis) {
            long cutoff = nowMillis - windowMillis;
            while (count > 0 && timestamps[head] <= cutoff) {
                head = (head + 1) % timestamps.length;
                count--;
            }

            if (count >= timestamps.length) {
                long oldest = timestamps[head];
                long remainingMillis = Math.max(1L, (oldest + windowMillis) - nowMillis);
                long retryAfterSeconds = (remainingMillis + 999L) / 1000L;
                return Decision.reject(retryAfterSeconds);
            }

            int tail = (head + count) % timestamps.length;
            timestamps[tail] = nowMillis;
            count++;
            return Decision.permit();
        }

        boolean isExpired(long nowMillis, long windowMillis) {
            return (nowMillis - lastSeenMillis) >= windowMillis;
        }
    }
}
