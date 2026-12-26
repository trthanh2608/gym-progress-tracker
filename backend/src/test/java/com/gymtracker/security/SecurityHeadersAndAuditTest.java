package com.gymtracker.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.controller.HealthController;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, HealthController.class}, properties = {
        "gym.security.proxy.mode=trusted-proxy",
        "gym.security.proxy.trusted-proxies=127.0.0.1",
        "gym.security.proxy.allowed-hosts=localhost,127.0.0.1",
        "gym.security.proxy.require-trusted-proxy=false",
        "gym.security.proxy.shared-secret=0123456789abcdef0123456789abcdef",
        "gym.security.proxy.trusted-proto=https",
        "gym.security.rate-limit.login.max-requests=2",
        "gym.security.rate-limit.login.window=60s",
        "logging.level.com.gymtracker.security.audit=INFO"
})
@Import({
        SecurityConfig.class,
        PasswordConfig.class,
        GlobalExceptionHandler.class,
        LoginAuthenticationProvider.class,
        RegistrationService.class
})
@ExtendWith(OutputCaptureExtension.class)
@ResourceLock("GLOBAL_LOGBACK_CONTEXT")
class SecurityHeadersAndAuditTest {

    private static final String PROXY_SECRET = "0123456789abcdef0123456789abcdef";
    private static final String PASSWORD = "Audit-Log-Synthetic!2026";
    private static final String SECRET_EMAIL = "synthetic-audit-person@example.test";
    private static final String SECRET_USER = "audituser";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private PasswordEncoder encoder;
    @Autowired private AuthRateLimiter rateLimiter;
    @MockitoBean private UserRepository users;
    @MockitoBean private DataSource dataSource;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        User stored = new User(42L, SECRET_USER, SECRET_EMAIL, encoder.encode(PASSWORD));
        when(users.findByUsernameIgnoreCase(SECRET_USER)).thenReturn(Optional.of(stored));
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User created = invocation.getArgument(0);
            created.setId(77L);
            return created;
        });
    }

    @Test
    void apiResponsesIncludeRequiredSecurityHeadersOnceAndOmitHstsOnPlainHttp() throws Exception {
        MvcResult httpResult = mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Permissions-Policy", SecurityConfig.PERMISSIONS_POLICY))
                .andExpect(header().string("Content-Security-Policy", SecurityConfig.API_CONTENT_SECURITY_POLICY))
                .andExpect(header().doesNotExist("Strict-Transport-Security"))
                .andReturn();

        for (String h : List.of("X-Content-Type-Options", "X-Frame-Options", "Referrer-Policy",
                "Permissions-Policy", "Content-Security-Policy")) {
            assertEquals(1, httpResult.getResponse().getHeaders(h).size(), "Duplicate header: " + h);
        }

        // Over verified HTTPS proxy, HSTS must be present alongside the same headers without duplicates.
        MvcResult httpsResult = mvc.perform(get("/api/auth/csrf")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "203.0.113.10")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", "max-age=31536000 ; includeSubDomains"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Permissions-Policy", SecurityConfig.PERMISSIONS_POLICY))
                .andExpect(header().string("Content-Security-Policy", SecurityConfig.API_CONTENT_SECURITY_POLICY))
                .andReturn();
        assertEquals(1, httpsResult.getResponse().getHeaders("Strict-Transport-Security").size());
    }

    @Test
    void auditLogsCaptureAllSecurityEventsWithoutSecretsOrPiiAndPreventLogForging(CapturedOutput output)
            throws Exception {
        // 1. CSRF rejection
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + SECRET_USER + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden());

        // 2. Fetch CSRF
        MockHttpSession initialSession = new MockHttpSession(null, "SENSITIVE-SESSION-TOKEN-789");
        MvcResult csrfRes = mvc.perform(get("/api/auth/csrf")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(initialSession))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode csrf = mapper.readTree(csrfRes.getResponse().getContentAsString());
        MockHttpSession session = (MockHttpSession) csrfRes.getRequest().getSession(false);
        String csrfHeader = csrf.path("headerName").asText();
        String csrfToken = csrf.path("token").asText();
        String sessionId = session.getId();

        // 3. Registration success & failure
        mvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newreg\",\"email\":\"newreg@example.test\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"email\":\"bad\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest());

        // 4. Failed login (wrong password + attempt with log injection newline) & rate limit exceeded
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + SECRET_USER + "\",\"password\":\"Wrong-Secret!1\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"forged\\n{\\\"event\\\":\\\"FAKE\\\"}\",\"password\":\"Wrong-Secret!2\"}"))
                .andExpect(status().isUnauthorized());
        // 3rd attempt hits 429 rate limit
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + SECRET_USER + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isTooManyRequests());

        // 5. Clear rate limit and perform successful login
        rateLimiter.clear();
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .session(session)
                        .header(csrfHeader, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + SECRET_USER + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());

        // 6. Expired/invalid session ID triggers SESSION_EXPIRED audit log
        mvc.perform(get("/api/auth/me")
                        .with(req -> {
                            req.setRemoteAddr("127.0.0.1");
                            req.setRequestedSessionId("EXPIRED-SESSION-ID-999");
                            req.setRequestedSessionIdValid(false);
                            return req;
                        })
                        .header("Host", "localhost"))
                .andExpect(status().isUnauthorized());

        // 7. Trusted proxy rejection (spoofed Host header)
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "evil.example"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", SecurityConfig.API_CONTENT_SECURITY_POLICY));

        // Direct unit check that control characters / JSON injection in any token are neutralized.
        String sanitized = SecurityAuditLogger.sanitizeToken("evil.example\r\n{\"event\":\"FAKE\"}");
        assertFalse(sanitized.contains("\r") || sanitized.contains("\n") || sanitized.contains("\""));

        String logs = output.getAll();
        for (String expectedEvent : List.of(
                "CSRF_REJECTED",
                "AUTH_REGISTRATION_SUCCESS",
                "AUTH_REGISTRATION_FAILURE",
                "AUTH_LOGIN_FAILURE",
                "RATE_LIMIT_EXCEEDED",
                "AUTH_LOGIN_SUCCESS",
                "SESSION_EXPIRED",
                "TRUSTED_PROXY_REJECTED")) {
            assertTrue(logs.contains("\"event\":\"" + expectedEvent + "\""), "Missing audit event: " + expectedEvent);
        }

        // Strict redaction checks: zero secrets, raw usernames/emails, session IDs, CSRF tokens, or forged events.
        for (String forbidden : List.of(
                PASSWORD,
                "Wrong-Secret!1",
                SECRET_USER,
                SECRET_EMAIL,
                "newreg@example.test",
                csrfToken,
                sessionId,
                "EXPIRED-SESSION-ID-999",
                PROXY_SECRET,
                "$2a$",
                "$2b$",
                "\"event\":\"FAKE\"",
                "evil.example")) {
            assertFalse(logs.contains(forbidden), "Sensitive or forged value leaked into logs: " + forbidden);
        }
    }
}
