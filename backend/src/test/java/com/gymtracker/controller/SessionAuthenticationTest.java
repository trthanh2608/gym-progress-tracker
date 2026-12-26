package com.gymtracker.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.dto.LoginRequest;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.AuthRateLimiter;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AuthController.class,
        properties = "gym.security.cors.allowed-origins=http://localhost:5173")
@Import({SecurityConfig.class, PasswordConfig.class, LoginAuthenticationProvider.class, RegistrationService.class})
@ExtendWith(OutputCaptureExtension.class)
class SessionAuthenticationTest {

    private static final String PASSWORD = "DemoPassphrase!2026";
    private static final String LOGIN = "{\"username\":\"  GYMSTUDENT  \",\"password\":\"" + PASSWORD + "\"}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private PasswordEncoder encoder;
    @Autowired private AuthRateLimiter rateLimiter;
    @MockitoBean private UserRepository users;
    private User user;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        user = new User(42L, "gymstudent", "student@example.com", encoder.encode(PASSWORD));
        when(users.findByUsernameIgnoreCase("GYMSTUDENT")).thenReturn(Optional.of(user));
    }

    @Test
    void loginEstablishesSessionRotatesIdAndReturnsOnlyPublicDetails(CapturedOutput output) throws Exception {
        Browser browser = csrf(null);
        String oldId = browser.session().getId();
        MvcResult login = login(browser, LOGIN, 200);
        JsonNode body = mapper.readTree(login.getResponse().getContentAsString());
        assertEquals(3, body.size());
        assertEquals(42, body.path("id").asLong());
        assertEquals("gymstudent", body.path("username").asText());
        assertEquals("student@example.com", body.path("email").asText());
        assertFalse(body.toString().contains(PASSWORD));
        assertFalse(body.toString().contains(user.getPassword()));
        assertNotEquals(oldId, browser.session().getId());

        SecurityContext context = (SecurityContext) browser.session().getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertTrue(context.getAuthentication().isAuthenticated());
        assertNull(context.getAuthentication().getCredentials());
        assertInstanceOf(SessionUser.class, context.getAuthentication().getPrincipal());
        assertFalse(mapper.writeValueAsString(context.getAuthentication()).contains(user.getPassword()));

        mvc.perform(get("/api/auth/me").session(browser.session()))
                .andExpect(status().isOk()).andExpect(content().json(body.toString()));
        verify(users).findByUsernameIgnoreCase("GYMSTUDENT");
        verify(users, never()).saveAndFlush(any());
        assertFalse(output.getAll().contains(PASSWORD));
        assertFalse(output.getAll().contains(user.getPassword()));
    }

    @Test
    void wrongPasswordAndUnknownUsernameReturnIdenticalGeneric401() throws Exception {
        Browser browser = csrf(null);
        String wrong = login(browser, LOGIN.replace(PASSWORD, "Incorrect8!"), 401)
                .getResponse().getContentAsString();
        String missing = login(browser, LOGIN.replace("GYMSTUDENT", "unknown"), 401)
                .getResponse().getContentAsString();
        assertEquals(wrong, missing);
        assertEquals("Invalid username or password", mapper.readTree(wrong).path("message").asText());
        mvc.perform(get("/api/auth/me").session(browser.session())).andExpect(status().isUnauthorized());
    }

    @Test
    void plaintextLegacyPasswordCannotAuthenticateAndIsNeverOverwritten() throws Exception {
        user.setPassword(PASSWORD);
        login(csrf(null), LOGIN, 401);
        assertEquals(PASSWORD, user.getPassword());
        verify(users, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "$2b$10$too-short", "{noop}DemoPassphrase!2026", "synthetic-unknown-format"})
    void unsupportedStoredCredentialsReturnGeneric401WithoutChangingAccount(String storedPassword) throws Exception {
        user.setPassword(storedPassword);
        Browser browser = csrf(null);

        MvcResult rejected = login(browser, LOGIN, 401);

        assertEquals("Invalid username or password",
                mapper.readTree(rejected.getResponse().getContentAsString()).path("message").asText());
        mvc.perform(get("/api/auth/me").session(browser.session())).andExpect(status().isUnauthorized());
        assertEquals(storedPassword, user.getPassword());
        verify(users, never()).save(any());
        verify(users, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "null", "[]", "{", "{\"username\":\"gymstudent\"}",
            "{\"password\":\"SensitiveRejectedValue\"}",
            "{\"username\":\" \",\"password\":\"SensitiveRejectedValue\"}",
            "{\"username\":\"gymstudent\",\"password\":\" \"}",
            "{\"username\":\"gymstudent\",\"password\":{\"value\":\"SensitiveRejectedValue\"}}"
    })
    void invalidRequestsReturnSafe400(String json, CapturedOutput output) throws Exception {
        String body = login(csrf(null), json, 400).getResponse().getContentAsString();
        assertFalse(body.contains("SensitiveRejectedValue"));
        assertFalse(output.getAll().contains("SensitiveRejectedValue"));
        verifyNoInteractions(users);
    }

    @Test
    void oversizedUsernameAndPasswordsReturn400() throws Exception {
        for (String json : new String[] {
                LOGIN.replace("GYMSTUDENT", "u".repeat(256)),
                LOGIN.replace(PASSWORD, "p".repeat(73)), LOGIN.replace(PASSWORD, "界".repeat(25))}) {
            login(csrf(null), json, 400);
        }
        verifyNoInteractions(users);
    }

    @Test
    void missingBodyReturns400WithValidCsrf() throws Exception {
        Browser browser = csrf(null);
        mvc.perform(post("/api/auth/login").session(browser.session())
                        .header(browser.header(), browser.token()).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(users);
    }

    @Test
    void meWithoutSessionReturnsJson401() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void loginAndRegistrationRequireCsrf() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        Browser browser = csrf(null);
        mvc.perform(post("/api/auth/login").session(browser.session()).header(browser.header(), "invalid")
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isForbidden());
        verifyNoInteractions(users);
    }

    @Test
    void logoutRequiresFreshCsrfAndInvalidatesAuthentication() throws Exception {
        Browser beforeLogin = csrf(null);
        login(beforeLogin, LOGIN, 200);
        mvc.perform(post("/api/auth/logout").session(beforeLogin.session()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(beforeLogin.session())
                        .header(beforeLogin.header(), beforeLogin.token()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").session(beforeLogin.session())).andExpect(status().isOk());

        Browser authenticated = csrf(beforeLogin.session());
        mvc.perform(post("/api/auth/logout").session(authenticated.session())
                        .header(authenticated.header(), authenticated.token()))
                .andExpect(status().isNoContent()).andExpect(cookie().maxAge("JSESSIONID", 0));
        assertTrue(authenticated.session().isInvalid());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        Browser afterLogout = csrf(null);
        mvc.perform(post("/api/auth/logout").session(afterLogout.session())
                        .header(authenticated.header(), authenticated.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousLogoutStillRequiresCsrfAndInvalidatesTheAnonymousSession() throws Exception {
        mvc.perform(post("/api/auth/logout")).andExpect(status().isForbidden());
        Browser browser = csrf(null);
        mvc.perform(post("/api/auth/logout").session(browser.session())
                        .header(browser.header(), browser.token()))
                .andExpect(status().isNoContent()).andExpect(cookie().maxAge("JSESSIONID", 0));
        assertTrue(browser.session().isInvalid());
    }

    @Test
    void credentialedCorsAllowsOnlyDevelopmentOrigin() throws Exception {
        mvc.perform(options("/api/auth/login").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-csrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/auth/login").header("Origin", "https://untrusted.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void newlyRegisteredBcryptAccountCanLogin() throws Exception {
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(99L);
            when(users.findByUsernameIgnoreCase("GYMSTUDENT")).thenReturn(Optional.of(saved));
            return saved;
        });
        Browser browser = csrf(null);
        mvc.perform(post("/api/auth/register").session(browser.session())
                        .header(browser.header(), browser.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\" gymstudent \",\"email\":\"student@example.com\",\"password\":\""
                                + PASSWORD + "\"}"))
                .andExpect(status().isCreated());
        login(browser, LOGIN, 200);
        mvc.perform(get("/api/auth/me").session(browser.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(99));
    }

    @Test
    void loginRequestDoesNotSerializePassword() throws Exception {
        LoginRequest request = mapper.readValue(LOGIN, LoginRequest.class);
        assertEquals(PASSWORD, request.getPassword());
        assertFalse(mapper.writeValueAsString(request).contains(PASSWORD));
        assertFalse(mapper.valueToTree(request).has("password"));
    }

    private Browser csrf(MockHttpSession session) throws Exception {
        var request = get("/api/auth/csrf");
        if (session != null) request.session(session);
        MvcResult result = mvc.perform(request).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"))
                .andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        return new Browser((MockHttpSession) result.getRequest().getSession(false),
                body.path("headerName").asText(), body.path("token").asText());
    }

    private MvcResult login(Browser browser, String json, int expectedStatus) throws Exception {
        return mvc.perform(post("/api/auth/login").session(browser.session())
                        .header(browser.header(), browser.token()).contentType(MediaType.APPLICATION_JSON)
                        .content(json)).andExpect(status().is(expectedStatus)).andReturn();
    }

    private record Browser(MockHttpSession session, String header, String token) { }
}
