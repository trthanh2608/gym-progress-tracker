package com.gymtracker.controller;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Minimal read-only health endpoints without exposing Spring Boot Actuator,
 * credentials, internal configuration, stack traces, or server identity metadata.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private static final int READINESS_QUERY_TIMEOUT_SECONDS = 2;
    private static final long READINESS_CACHE_TTL_NANOS = TimeUnit.SECONDS.toNanos(2);
    private static final HealthStatus UP = new HealthStatus("UP");
    private static final HealthStatus DOWN = new HealthStatus("DOWN");

    private final ObjectProvider<DataSource> dataSourceProvider;
    private final AtomicBoolean acceptingTraffic = new AtomicBoolean(false);
    private final Object readinessLock = new Object();
    private LongSupplier nanoTimeSupplier = System::nanoTime;
    private volatile boolean cachedDatabaseReady = false;
    private volatile long cacheExpiresAtNanos = Long.MIN_VALUE;
    private volatile boolean cacheInitialized = false;

    public HealthController(ObjectProvider<DataSource> dataSourceProvider) {
        this.dataSourceProvider = dataSourceProvider;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onApplicationReady() {
        acceptingTraffic.set(true);
    }

    @EventListener(ContextClosedEvent.class)
    void onContextClosed() {
        acceptingTraffic.set(false);
    }

    void setAcceptingTraffic(boolean ready) {
        acceptingTraffic.set(ready);
    }

    void resetReadinessCache() {
        synchronized (readinessLock) {
            cacheInitialized = false;
            cachedDatabaseReady = false;
            cacheExpiresAtNanos = Long.MIN_VALUE;
        }
    }

    void setNanoTimeSupplier(LongSupplier supplier) {
        synchronized (readinessLock) {
            this.nanoTimeSupplier = supplier;
        }
    }

    @GetMapping("/live")
    public ResponseEntity<HealthStatus> live() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(UP);
    }

    @GetMapping("/ready")
    public ResponseEntity<HealthStatus> ready() {
        if (acceptingTraffic.get() && isDatabaseReady()) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(UP);
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(DOWN);
    }

    private boolean isDatabaseReady() {
        long now = nanoTimeSupplier.getAsLong();
        if (cacheInitialized && now < cacheExpiresAtNanos) {
            return cachedDatabaseReady;
        }
        synchronized (readinessLock) {
            now = nanoTimeSupplier.getAsLong();
            if (cacheInitialized && now < cacheExpiresAtNanos) {
                return cachedDatabaseReady;
            }
            boolean ready = queryDatabaseReadiness();
            cachedDatabaseReady = ready;
            cacheExpiresAtNanos = nanoTimeSupplier.getAsLong() + READINESS_CACHE_TTL_NANOS;
            cacheInitialized = true;
            return ready;
        }
    }

    private boolean queryDatabaseReadiness() {
        DataSource dataSource = dataSourceProvider.getIfAvailable();
        if (dataSource == null) {
            return false;
        }
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(READINESS_QUERY_TIMEOUT_SECONDS);
            try (ResultSet rows = statement.executeQuery("SELECT 1")) {
                return rows.next() && rows.getInt(1) == 1;
            }
        } catch (Exception ignored) {
            // Never expose JDBC URLs, credentials, driver versions, or SQL error messages.
            return false;
        }
    }

    public record HealthStatus(String status) {
    }
}
