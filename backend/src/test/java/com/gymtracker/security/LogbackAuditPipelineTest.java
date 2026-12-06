package com.gymtracker.security;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LogbackAuditPipelineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void auditLoggerFailureDoesNotThrowOrBreakAuthenticationFlow() {
        Logger failingLogger = mock(Logger.class);
        when(failingLogger.isInfoEnabled()).thenReturn(true);
        when(failingLogger.isWarnEnabled()).thenReturn(true);
        when(failingLogger.isErrorEnabled()).thenReturn(true);
        doThrow(new RuntimeException("disk full")).when(failingLogger).info(anyString());
        doThrow(new RuntimeException("disk full")).when(failingLogger).warn(anyString());
        doThrow(new RuntimeException("disk full")).when(failingLogger).error(anyString());

        SecurityAuditLogger auditLogger = new SecurityAuditLogger(
                Clock.fixed(Instant.parse("2026-12-06T03:00:00Z"), ZoneOffset.UTC),
                failingLogger);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("198.51.100.10");

        assertDoesNotThrow(() -> auditLogger.loginSuccess(request, 42L));
        assertDoesNotThrow(() -> auditLogger.loginFailure(request));
        assertDoesNotThrow(() -> auditLogger.loginUnexpectedFailure(request, new IllegalStateException("Synthetic")));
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
