package com.gymtracker.security;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("GLOBAL_LOGBACK_CONTEXT")
class LogbackAuditPipelineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void auditLoggerFailureIncrementsCounterAndEmitsThrottledSecretFreeFallback() {
        Logger failingLogger = mock(Logger.class);
        when(failingLogger.isInfoEnabled()).thenReturn(true);
        when(failingLogger.isWarnEnabled()).thenReturn(true);
        when(failingLogger.isErrorEnabled()).thenReturn(true);
        doThrow(new RuntimeException("disk full on /var/log/secret")).when(failingLogger).info(anyString());
        doThrow(new RuntimeException("disk full on /var/log/secret")).when(failingLogger).warn(anyString());
        doThrow(new RuntimeException("disk full on /var/log/secret")).when(failingLogger).error(anyString());

        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T03:00:00Z"));
        Clock mutableClock = new Clock() {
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
                return now.get();
            }
        };
        List<String> fallbackLines = new ArrayList<>();
        SecurityAuditLogger auditLogger = new SecurityAuditLogger(mutableClock, failingLogger, fallbackLines::add);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("198.51.100.10");

        assertDoesNotThrow(() -> auditLogger.loginSuccess(request, 42L));
        assertDoesNotThrow(() -> auditLogger.loginFailure(request));
        assertDoesNotThrow(() -> auditLogger.loginUnexpectedFailure(request, new IllegalStateException("Synthetic")));

        assertEquals(3L, auditLogger.getDroppedEventCount());
        assertEquals(1, fallbackLines.size());
        assertEquals("{\"event\":\"AUDIT_LOG_WRITE_FAILURE\",\"droppedEvents\":1}", fallbackLines.get(0));

        // After >= 60s throttle window passes, fallback diagnostic emits updated count once more.
        now.set(now.get().plusSeconds(65));
        assertDoesNotThrow(() -> auditLogger.csrfRejected(request));
        assertEquals(4L, auditLogger.getDroppedEventCount());
        assertEquals(2, fallbackLines.size());
        assertEquals("{\"event\":\"AUDIT_LOG_WRITE_FAILURE\",\"droppedEvents\":4}", fallbackLines.get(1));

        String combinedFallback = String.join("\n", fallbackLines);
        assertFalse(combinedFallback.contains("198.51.100.10"));
        assertFalse(combinedFallback.contains("disk full"));
        assertFalse(combinedFallback.contains("/api/auth/login"));

        // Even a throwing fallback sink must not break authentication or throw.
        SecurityAuditLogger brokenSinkLogger = new SecurityAuditLogger(
                mutableClock, failingLogger, msg -> { throw new RuntimeException("stderr closed"); });
        assertDoesNotThrow(() -> brokenSinkLogger.loginSuccess(request, 7L));
        assertEquals(1L, brokenSinkLogger.getDroppedEventCount());
    }

    @Test
    void concurrentAuditFailuresIncrementCountDeterministicallyWithRateLimitedSecretFreeFallback()
            throws Exception {
        Logger failingLogger = mock(Logger.class);
        when(failingLogger.isWarnEnabled()).thenReturn(true);
        doThrow(new RuntimeException("concurrent write fault")).when(failingLogger).warn(anyString());

        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T03:00:00Z"));
        Clock mutableClock = new Clock() {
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
                return now.get();
            }
        };
        List<String> fallbackLines = Collections.synchronizedList(new ArrayList<>());
        SecurityAuditLogger auditLogger = new SecurityAuditLogger(mutableClock, failingLogger, fallbackLines::add);

        int threads = 16;
        int perThread = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
                        req.setRemoteAddr("203.0.113.77");
                        for (int i = 0; i < perThread; i++) {
                            auditLogger.loginFailure(req);
                        }
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(done.await(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(threads * perThread, auditLogger.getDroppedEventCount());
        assertEquals(1, fallbackLines.size(), "Concurrent burst within 60s must emit exactly 1 fallback line");
        verify(failingLogger, times(threads * perThread)).warn(anyString());

        // Advance clock >= 60s and run another 16 concurrent threads -> emits 2nd fallback line.
        now.set(now.get().plusSeconds(65));
        CountDownLatch ready2 = new CountDownLatch(threads);
        CountDownLatch start2 = new CountDownLatch(1);
        CountDownLatch done2 = new CountDownLatch(threads);
        ExecutorService pool2 = Executors.newFixedThreadPool(threads);
        try {
            for (int t = 0; t < threads; t++) {
                pool2.submit(() -> {
                    ready2.countDown();
                    try {
                        start2.await(5, TimeUnit.SECONDS);
                        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
                        req.setRemoteAddr("203.0.113.77");
                        auditLogger.loginFailure(req);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done2.countDown();
                    }
                });
            }
            assertTrue(ready2.await(5, TimeUnit.SECONDS));
            start2.countDown();
            assertTrue(done2.await(10, TimeUnit.SECONDS));
        } finally {
            pool2.shutdownNow();
        }

        assertEquals(threads * (perThread + 1), auditLogger.getDroppedEventCount());
        assertEquals(2, fallbackLines.size());
        String allFallback = String.join("\n", fallbackLines);
        assertFalse(allFallback.contains("203.0.113.77"));
        assertFalse(allFallback.contains("concurrent write fault"));
    }

    @Test
    void privateProdLogbackRefusesToStartAppendersOrCreateFilesWhenLogDirIsEmptyRelativeUncOrTraversal() {
        LogbackLoggingSystem loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        Path relativeDir = Path.of("relative-logback-should-not-exist");
        Path traversalDir = Path.of("../escaped-logback-should-not-exist");
        try {
            for (String invalidDir : List.of(
                    "",
                    relativeDir.toString(),
                    "\\\\server\\share\\logs",
                    "/\\server\\share\\logs",
                    traversalDir.toString())) {
                MockEnvironment env = new MockEnvironment();
                env.setActiveProfiles("private-prod");
                env.setProperty("gym.logging.dir", invalidDir);

                loggingSystem.cleanUp();
                loggingSystem.beforeInitialize();
                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> loggingSystem.initialize(new LoggingInitializationContext(env), null, null));
                assertTrue(failure.getMessage().contains("Refusing to start file appender"));

                LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
                Appender<ILoggingEvent> appFile = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("APP_FILE");
                Appender<ILoggingEvent> auditFile = loggerContext.getLogger(SecurityAuditLogger.LOGGER_NAME)
                        .getAppender("AUDIT_FILE");
                assertInstanceOf(com.gymtracker.config.ValidatedRollingFileAppender.class, appFile);
                assertInstanceOf(com.gymtracker.config.ValidatedRollingFileAppender.class, auditFile);
                assertFalse(appFile.isStarted());
                assertFalse(auditFile.isStarted());
                assertTrue(Files.notExists(relativeDir));
                assertTrue(Files.notExists(traversalDir));
            }
        } finally {
            loggingSystem.cleanUp();
            Runnable shutdown = loggingSystem.getShutdownHandler();
            if (shutdown != null) {
                shutdown.run();
            }
            loggingSystem.cleanUp();
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), null, null);
        }
    }

    @Test
    void privateProdLogbackSeparatesAppAndAuditLogsWithJsonFormatAndBoundedRotation(
            @TempDir Path tempDir) throws Exception {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("private-prod");
        env.setProperty("gym.logging.dir", tempDir.toString());
        env.setProperty("gym.logging.app.max-file-size", "5MB");
        env.setProperty("gym.logging.app.max-history", "14");
        env.setProperty("gym.logging.app.total-size-cap", "200MB");
        env.setProperty("gym.logging.audit.max-file-size", "10MB");
        env.setProperty("gym.logging.audit.max-history", "90");
        env.setProperty("gym.logging.audit.total-size-cap", "1GB");

        LogbackLoggingSystem loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.cleanUp();
        try {
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(env), null, null);

            LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
            ch.qos.logback.classic.Logger rootLogger = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
            ch.qos.logback.classic.Logger auditClassicLogger =
                    loggerContext.getLogger(SecurityAuditLogger.LOGGER_NAME);

            assertFalse(auditClassicLogger.isAdditive());
            assertEquals(Level.INFO, auditClassicLogger.getEffectiveLevel());
            assertEquals(Level.WARN, loggerContext.getLogger("org.hibernate").getEffectiveLevel());
            for (String offLogger : List.of(
                    "org.hibernate.SQL",
                    "org.hibernate.SQL_SLOW",
                    "org.hibernate.orm.jdbc.bind",
                    "org.hibernate.orm.jdbc.extract",
                    "org.hibernate.engine.jdbc.spi.SqlExceptionHelper",
                    "org.hibernate.tool.hbm2ddl",
                    "org.springframework.jdbc.core",
                    "org.jooq")) {
                assertEquals(Level.OFF, loggerContext.getLogger(offLogger).getEffectiveLevel());
            }
            for (String errorLogger : List.of(
                    "org.springframework.web",
                    "org.springframework.http",
                    "org.springframework.core.codec")) {
                assertEquals(Level.ERROR, loggerContext.getLogger(errorLogger).getEffectiveLevel());
            }

            Appender<ILoggingEvent> appFile = rootLogger.getAppender("APP_FILE");
            Appender<ILoggingEvent> auditFile = auditClassicLogger.getAppender("AUDIT_FILE");
            assertInstanceOf(RollingFileAppender.class, appFile);
            assertInstanceOf(RollingFileAppender.class, auditFile);

            RollingFileAppender<ILoggingEvent> auditRolling = (RollingFileAppender<ILoggingEvent>) auditFile;
            assertInstanceOf(SizeAndTimeBasedRollingPolicy.class, auditRolling.getRollingPolicy());
            SizeAndTimeBasedRollingPolicy<?> auditPolicy =
                    (SizeAndTimeBasedRollingPolicy<?>) auditRolling.getRollingPolicy();
            assertEquals(90, auditPolicy.getMaxHistory());
            assertTrue(auditPolicy.getFileNamePattern().endsWith("gym-tracker-security-audit.%d{yyyy-MM-dd}.%i.log.gz"));

            SecurityAuditLogger securityAuditLogger = new SecurityAuditLogger(
                    Clock.fixed(Instant.parse("2026-12-06T03:00:00Z"), ZoneOffset.UTC));
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
            request.setRemoteAddr("203.0.113.50");

            securityAuditLogger.loginSuccess(request, 99L);
            securityAuditLogger.trustedProxyRejected(request, "untrusted_peer");
            LoggerFactory.getLogger("com.gymtracker.TestAppComponent").info("Synthetic application readiness check");

            Path auditLogPath = tempDir.resolve("gym-tracker-security-audit.log");
            Path appLogPath = tempDir.resolve("gym-tracker-app.log");
            assertTrue(Files.exists(auditLogPath), "Audit log file should exist in tempDir");
            assertTrue(Files.exists(appLogPath), "App log file should exist in tempDir");

            List<String> auditLines = Files.readAllLines(auditLogPath);
            assertEquals(2, auditLines.size());
            JsonNode firstEvent = MAPPER.readTree(auditLines.get(0));
            assertEquals("AUTH_LOGIN_SUCCESS", firstEvent.path("event").asText());
            assertEquals("u_99", firstEvent.path("userRef").asText());
            assertTrue(firstEvent.path("clientRef").asText().startsWith("ip_"));
            assertFalse(auditLines.get(0).contains("203.0.113.50"));

            String appContent = Files.readString(appLogPath);
            assertTrue(appContent.contains("Synthetic application readiness check"));
            assertFalse(appContent.contains("AUTH_LOGIN_SUCCESS"));
            assertFalse(appContent.contains("TRUSTED_PROXY_REJECTED"));
        } finally {
            loggingSystem.cleanUp();
            Runnable shutdown = loggingSystem.getShutdownHandler();
            if (shutdown != null) {
                shutdown.run();
            }
            // Restore clean !private-prod console-only logging so later tests never write to workspace logs/.
            loggingSystem.cleanUp();
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), null, null);
        }
    }
}
