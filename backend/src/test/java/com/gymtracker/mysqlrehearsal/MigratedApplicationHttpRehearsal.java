package com.gymtracker.mysqlrehearsal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.GymTrackerApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.gymtracker.mysqlrehearsal.GeneratedIdentityApplicationRehearsal.upgradeLegacy;
import static com.gymtracker.mysqlrehearsal.IdentityCompatibilityRehearsal.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = {GymTrackerApplication.class, GeneratedIdentityApplicationRehearsal.RaceConfiguration.class},
        properties = {"spring.config.location=classpath:/application.yml", "server.address=127.0.0.1",
                "gym.security.rate-limit.login.max-requests=20",
                "gym.security.rate-limit.register.max-requests=20",
                "spring.datasource.url=" + GeneratedIdentityApplicationRehearsal.VerifiedApplication.UNUSABLE_JDBC_URL})
@ActiveProfiles("cutover")
@ContextConfiguration(initializers = MigratedApplicationHttpRehearsal.HttpFixture.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MigratedApplicationHttpRehearsal {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @LocalServerPort private int port;
    @Autowired private DataSource source;
    @Autowired private ApplicationContext application;
    @Autowired private GeneratedIdentityApplicationRehearsal.RaceEncoder encoder;

    static class HttpFixture extends GeneratedIdentityApplicationRehearsal.VerifiedApplication {
        @Override
        DataSource prepare(VerifiedMysql mysql, Path staged) {
            return upgradeLegacy(mysql, staged, "upgrade_http");
        }
    }

    @Test
    void cutoverProfileValidatesTheSchemaWithoutStartingFlywayOrSqlInitialization() {
        var env = application.getEnvironment();
        assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("never");
        assertThat(env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class)).isFalse();
        assertThat(env.getProperty("spring.flyway.clean-disabled", Boolean.class)).isTrue();
        assertThat(env.getProperty("spring.jpa.show-sql", Boolean.class)).isFalse();
        assertThat(application.getBeansOfType(Flyway.class)).isEmpty();
        assertThat(MysqlFlywayRehearsal.history(new JdbcTemplate(source)))
                .extracting(row -> row.get("version")).containsExactly("1", "2");
    }

    @Test
    @Timeout(35)
    void realHttpPreservesLegacyIdentitySessionCsrfAndEveryOwnerScope() throws Exception {
        assertThat(send("GET", "/api/exercises/7/progress", null, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/login", null, Map.of("username", "Alice", "password", PASSWORD)).statusCode())
                .isEqualTo(403);
        for (var aliases : Map.of(17, List.of("Alice", "ALICE"), 18, List.of("CAFE", "Cafe\u0301"),
                19, List.of("STRASSE", "Straße"), 20, List.of("ia", "\u0131a")).entrySet()) {
            for (String alias : aliases.getValue()) {
                login(alias, aliases.getKey());
            }
        }

        var alice = login(" ALICE ", 17);
        var cafe = login("CAFE", 18);
        assertThat(json(expect(send("GET", "/api/auth/me", cafe, null), 200)).path("username").asText()).isEqualTo("Café");
        for (String endpoint : List.of("workout-logs", "exercise-sets", "nutrition-logs", "body-weight-logs")) {
            assertOnlyOwner(endpoint, alice, 17);
            assertOnlyOwner(endpoint, cafe, 18);
        }
        assertProgress(alice, 23.5);
        assertProgress(cafe, 35.25);
        expect(send("DELETE", "/api/exercise-sets/18", refreshCsrf(alice), null), 404);
        assertOnlyOwner("exercise-sets", cafe, 18);
        expect(send("POST", "/api/auth/logout", new Session(cafe.cookie(), null), null), 403);
        expect(send("POST", "/api/auth/logout", refreshCsrf(cafe), null), 204);
        expect(send("GET", "/api/auth/me", cafe, null), 401);
    }

    @Test
    @Timeout(35)
    void realHttpRegistrationRacesPersistOneAccountAndNeverExposeSql() throws Exception {
        var jdbc = new JdbcTemplate(source);
        int original = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        var registered = register(newAccount("SocketAccount", "socket-account@example.test"), refreshCsrf(null));
        var account = json(expect(registered, 201));
        assertThat(account.path("id").asInt()).isPositive();
        login("socketaccount", account.path("id").asInt());
        assertError(register(newAccount("SOCKETACCOUNT", "socket-other@example.test"), refreshCsrf(null)), 409,
                "Username is already in use");
        race(jdbc, newAccount("Socket-ia", "socket-ia@example.test"), newAccount("Socket-\u0131a", "socket-dotless@example.test"),
                "Username is already in use");
        race(jdbc, newAccount("SocketEmailLeft", "SOCKET-SHARED@example.test"),
                newAccount("SocketEmailRight", "socket-shared@example.test"), "Email is already in use");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(original + 3);
    }

    private void race(JdbcTemplate jdbc, Map<String, String> first, Map<String, String> second, String message) throws Exception {
        var leftSession = refreshCsrf(null);
        var rightSession = refreshCsrf(null);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        var workers = Executors.newFixedThreadPool(2);
        encoder.arm();
        try {
            var left = workers.submit(() -> register(first, leftSession));
            var right = workers.submit(() -> register(second, rightSession));
            var results = List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
            assertThat(results).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
            for (HttpResponse<String> response : results) {
                if (response.statusCode() == 409) {
                    assertError(response, 409, message);
                } else {
                    assertThat(json(expect(response, 201)).path("id").asLong()).isPositive();
                }
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(before + 1);
        } finally {
            encoder.disarm();
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private Session login(String username, int id) throws Exception {
        var anonymous = refreshCsrf(null);
        var response = expect(send("POST", "/api/auth/login", anonymous, Map.of("username", username, "password", PASSWORD)), 200);
        assertThat(json(response).path("id").asInt()).isEqualTo(id);
        String cookie = cookie(response);
        assertThat(cookie).isNotEqualTo(anonymous.cookie());
        return new Session(cookie, null);
    }

    private Session refreshCsrf(Session session) throws Exception {
        var response = expect(send("GET", "/api/auth/csrf", session, null), 200);
        return new Session(session == null ? cookie(response) : session.cookie(), json(response));
    }

    private static String cookie(HttpResponse<String> response) {
        String cookie = response.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith("JSESSIONID="))
                .findFirst().orElseThrow();
        assertThat(cookie).contains("Secure", "HttpOnly", "SameSite=Lax");
        return cookie.split(";", 2)[0];
    }

    private void assertOnlyOwner(String endpoint, Session session, int id) throws Exception {
        var result = json(expect(send("GET", "/api/" + endpoint, session, null), 200));
        assertThat(result.size()).isEqualTo(1);
        assertThat(result.get(0).path("id").asInt()).isEqualTo(id);
    }

    private void assertProgress(Session session, double weight) throws Exception {
        var progress = json(expect(send("GET", "/api/exercises/7/progress", session, null), 200));
        assertThat(progress.size()).isEqualTo(1);
        assertThat(progress.get(0).path("weight").asDouble()).isEqualTo(weight);
        assertThat(progress.get(0).path("reps").asInt()).isEqualTo(8);
    }

    private HttpResponse<String> register(Map<String, String> account, Session session) throws Exception {
        return send("POST", "/api/auth/register", session, account);
    }

    private static Map<String, String> newAccount(String name, String email) {
        return Map.of("username", name, "email", email, "password", PASSWORD);
    }

    private HttpResponse<String> send(String method, String endpoint, Session session, Map<String, String> body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + endpoint)).timeout(Duration.ofSeconds(12));
        // Only this loopback smoke test manually transports the secure cookie without TLS.
        if (session != null) {
            request.header("Cookie", session.cookie());
            if (session.csrf() != null) {
                request.header(session.csrf().path("headerName").asText(), session.csrf().path("token").asText());
            }
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        return client.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> expect(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.body()).doesNotContain(PASSWORD, "\"password\"", "$2a$", "$2b$", "$2y$",
                "SQLState", "uq_users_", "Duplicate entry");
        return response;
    }

    private static void assertError(HttpResponse<String> response, int status, String message) throws Exception {
        assertThat(json(expect(response, status))).isEqualTo(JSON.valueToTree(Map.of("status", status, "message", message, "error", message)));
    }

    private static JsonNode json(HttpResponse<String> response) throws Exception {
        return JSON.readTree(response.body());
    }

    private record Session(String cookie, JsonNode csrf) { }
}
