package com.gymtracker.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AuthController.class, properties = {
        "gym.security.rate-limit.enabled=true",
        "gym.security.rate-limit.login.max-requests=3",
        "gym.security.rate-limit.login.window=60s",
        "gym.security.rate-limit.register.max-requests=2",
        "gym.security.rate-limit.register.window=120s",
        "gym.security.rate-limit.csrf.max-requests=10",
        "gym.security.rate-limit.csrf.window=60s",
        "gym.security.proxy.mode=direct"
})
@Import({
        AuthRateLimitTest.ClockConfig.class,
        SecurityConfig.class,
        PasswordConfig.class,
        GlobalExceptionHandler.class,
        LoginAuthenticationProvider.class,
        RegistrationService.class
})
@ExtendWith(OutputCaptureExtension.class)
class AuthRateLimitTest {

    private static final String PASSWORD = "Synthetic-RateLimit!2026";

    @TestConfiguration
    static class ClockConfig {
        @Bean
        InMemoryAuthRateLimiterTest.MutableClock testClock() {
            return new InMemoryAuthRateLimiterTest.MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private PasswordEncoder encoder;
    @Autowired private AuthRateLimiter rateLimiter;
    @Autowired private InMemoryAuthRateLimiterTest.MutableClock clock;
    @MockitoBean private UserRepository users;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        User existing = new User(42L, "gymstudent", "student@example.com", encoder.encode(PASSWORD));
        when(users.findByUsernameIgnoreCase("gymstudent")).thenReturn(Optional.of(existing));
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(99L);
            return saved;
        });
    }

    @Test
    void loginWithinLimitWorksAndExcessiveAttemptsReturn429WithRetryAfterAndRecover(CapturedOutput output) throws Exception {
        Browser browser = fetchCsrf("198.51.100.10", null);
        // 1st attempt: wrong password -> 401
        login(browser, "198.51.100.10", "gymstudent", "Wrong-Secret!1", 401);
        // 2nd attempt: unknown user -> identical 401
        login(browser, "198.51.100.10", "nonexistent", "Wrong-Secret!2", 401);
        // 3rd attempt: valid password -> 200
        login(browser, "198.51.100.10", "gymstudent", PASSWORD, 200);

        // 4th attempt within window -> 429 with Retry-After and safe generic message
        Browser fresh = fetchCsrf("198.51.100.10", null);
        MvcResult blocked = login(fresh, "198.51.100.10", "gymstudent", "Sensitive-Password!99", 429);
        long retryAfter = Long.parseLong(blocked.getResponse().getHeader("Retry-After"));
        assertEquals(60L, retryAfter);
        assertEquals("no-store", blocked.getResponse().getHeader("Cache-Control"));
        JsonNode body = mapper.readTree(blocked.getResponse().getContentAsString());
        assertEquals(429, body.path("status").asInt());
        assertEquals("Too many requests. Please try again later.", body.path("message").asText());
        assertEquals(60L, body.path("retryAfterSeconds").asLong());
        assertFalse(blocked.getResponse().getContentAsString().contains("Sensitive-Password!99"));
        assertFalse(blocked.getResponse().getContentAsString().contains("gymstudent"));
        assertFalse(output.getAll().contains("Sensitive-Password!99"));
        assertFalse(output.getAll().contains(PASSWORD));

        // Unknown username receives the exact same 429 body (no account existence leakage).
        MvcResult blockedUnknown = login(fresh, "198.51.100.10", "totally-unknown-user", "Sensitive-Password!99", 429);
        assertEquals(blocked.getResponse().getContentAsString(), blockedUnknown.getResponse().getContentAsString());

        // Different legitimate client IP is NOT blocked.
        Browser otherClient = fetchCsrf("203.0.113.20", null);
        login(otherClient, "203.0.113.20", "gymstudent", PASSWORD, 200);

        // Advance clock past 60s window -> original client recovers cleanly.
        clock.advance(Duration.ofSeconds(61));
        login(fresh, "198.51.100.10", "gymstudent", PASSWORD, 200);
    }

    @Test
    void registrationRateLimitIsIndependentFromLogin() throws Exception {
        Browser browser = fetchCsrf("198.51.100.30", null);
        register(browser, "198.51.100.30", "userone", "one@example.test", 201);
        register(browser, "198.51.100.30", "usertwo", "two@example.test", 201);
        MvcResult blocked = register(browser, "198.51.100.30", "userthree", "three@example.test", 429);
        assertEquals("120", blocked.getResponse().getHeader("Retry-After"));

        // Login from the same client still succeeds because buckets are independent.
        login(browser, "198.51.100.30", "gymstudent", PASSWORD, 200);
    }

    @Test
    void spoofedForwardingHeadersCannotBypassRateLimitsInDirectMode() throws Exception {
        Browser browser = fetchCsrf("198.51.100.40", null);
        for (int i = 1; i <= 3; i++) {
            mvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr("198.51.100.40"); return req; })
                            .session(browser.session())
                            .header(browser.header(), browser.token())
                            .header("X-Forwarded-For", "203.0.113." + i)
                            .header("Forwarded", "for=203.0.113." + i + ";proto=https")
                            .header("X-Real-IP", "192.0.2." + i)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"gymstudent\",\"password\":\"Wrong-Pass!1\"}"))
                    .andExpect(status().isUnauthorized());
        }

        // 4th attempt with yet another spoofed IP still hits 429.
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.40"); return req; })
                        .session(browser.session())
                        .header(browser.header(), browser.token())
                        .header("X-Forwarded-For", "203.0.113.99")
                        .header("Forwarded", "for=203.0.113.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"gymstudent\",\"password\":\"Wrong-Pass!1\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void csrfProtectionRemainsActiveAndCsrfEndpointIsRateLimitedBeforeSessionCreation() throws Exception {
        // Missing CSRF is rejected with 403 and does not consume login budget.
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr("198.51.100.50"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"gymstudent\",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isForbidden());
        }
        Browser browser = fetchCsrf("198.51.100.50", null);
        login(browser, "198.51.100.50", "gymstudent", PASSWORD, 200);

        // Exhaust CSRF limit (10 requests) for another IP; 11th returns 429 without creating a session.
        for (int i = 0; i < 10; i++) {
            mvc.perform(get("/api/auth/csrf")
                            .with(req -> { req.setRemoteAddr("198.51.100.51"); return req; }))
                    .andExpect(status().isOk());
        }
        MvcResult blockedCsrf = mvc.perform(get("/api/auth/csrf")
                        .with(req -> { req.setRemoteAddr("198.51.100.51"); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andReturn();
        assertNull(blockedCsrf.getRequest().getSession(false),
                "Blocked CSRF request must not create an anonymous HttpSession");
    }

    private Browser fetchCsrf(String remoteAddr, MockHttpSession session) throws Exception {
        var reqBuilder = get("/api/auth/csrf")
                .with(req -> { req.setRemoteAddr(remoteAddr); return req; });
        if (session != null) {
            reqBuilder.session(session);
        }
        MvcResult res = mvc.perform(reqBuilder).andExpect(status().isOk()).andReturn();
        JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
        return new Browser((MockHttpSession) res.getRequest().getSession(false),
                body.path("headerName").asText(), body.path("token").asText());
    }

    private MvcResult login(Browser browser, String remoteAddr, String username, String password, int expectedStatus)
            throws Exception {
        return mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr(remoteAddr); return req; })
                        .session(browser.session())
                        .header(browser.header(), browser.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    private MvcResult register(Browser browser, String remoteAddr, String username, String email, int expectedStatus)
            throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr(remoteAddr); return req; })
                        .session(browser.session())
                        .header(browser.header(), browser.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"email\":\"" + email
                                + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    private record Browser(MockHttpSession session, String header, String token) {
    }
}
