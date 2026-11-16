package com.gymtracker.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.service.RegistrationService;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Exercises real Tomcat cookie issuance, fixation protection, and replay after logout. No datasource is created. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = HttpSessionIntegrationTest.TestApplication.class)
class HttpSessionIntegrationTest {

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class})
    @Import({AuthController.class, WorkoutLogController.class, GlobalExceptionHandler.class, SecurityConfig.class, PasswordConfig.class,
            LoginAuthenticationProvider.class, RegistrationService.class})
    static class TestApplication { }

    @LocalServerPort private int port;
    @Autowired private ObjectMapper mapper;
    @Autowired private PasswordEncoder encoder;
    @MockBean private UserRepository users;
    @MockBean private WorkoutLogService workouts;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void realSessionCookieIsSecureRotatesAndCannotBeReplayedAfterLogout() throws Exception {
        String password = "DemoPassphrase!2026";
        when(users.findByUsernameIgnoreCase("gymstudent")).thenReturn(Optional.of(
                new User(42L, "gymstudent", "student@example.com", encoder.encode(password))));

        HttpResponse<String> csrfResponse = send("GET", "/csrf", null, null, null);
        assertEquals(200, csrfResponse.statusCode());
        String setCookie = csrfResponse.headers().firstValue("set-cookie").orElseThrow();
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("Secure"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        String anonymousCookie = setCookie.split(";", 2)[0];
        JsonNode csrf = mapper.readTree(csrfResponse.body());
        assertEquals(401, send("GET", "/api/workout-logs", anonymousCookie, null, null).statusCode());

        HttpResponse<String> login = send("POST", "/login", anonymousCookie, csrf,
                "{\"username\":\"gymstudent\",\"password\":\"" + password + "\"}");
        assertEquals(200, login.statusCode());
        assertFalse(login.body().contains(password));
        String authenticatedCookie = login.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];
        assertNotEquals(anonymousCookie, authenticatedCookie);
        assertEquals(401, send("GET", "/me", anonymousCookie, null, null).statusCode());
        HttpResponse<String> me = send("GET", "/me", authenticatedCookie, null, null);
        assertEquals(200, me.statusCode());
        assertEquals(42L, mapper.readTree(me.body()).path("id").asLong());
        assertEquals(200, send("GET", "/api/workout-logs", authenticatedCookie, null, null).statusCode());
        assertEquals(200, send("GET", "/api/workout-logs/history", authenticatedCookie, null, null).statusCode());

        assertEquals(403, send("POST", "/logout", authenticatedCookie, csrf, "").statusCode());
        JsonNode newCsrf = mapper.readTree(send("GET", "/csrf", authenticatedCookie, null, null).body());
        assertEquals(204, send("POST", "/logout", authenticatedCookie, newCsrf, "").statusCode());
        // Replay the actual old cookie against the container, not just an empty MockMvc request.
        assertEquals(401, send("GET", "/me", authenticatedCookie, null, null).statusCode());
        assertEquals(401, send("GET", "/api/workout-logs", authenticatedCookie, null, null).statusCode());
    }

    private HttpResponse<String> send(String method, String path, String cookie, JsonNode csrf, String body)
            throws Exception {
        String apiPath = path.startsWith("/api/") ? path : "/api/auth" + path;
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + apiPath));
        // Explicit cookie headers let this loopback-only test inspect Secure cookies without a TLS server.
        if (cookie != null) request.header("Cookie", cookie);
        if (csrf != null) request.header(csrf.path("headerName").asText(), csrf.path("token").asText());
        if (body != null) request.header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
