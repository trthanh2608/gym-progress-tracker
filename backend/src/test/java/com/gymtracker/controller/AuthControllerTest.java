package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.dto.RegistrationRequest;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.AuthRateLimiter;
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class, properties = {
        "logging.level.root=OFF",
        "logging.level.org.springframework=OFF",
        "logging.level.com.gymtracker=OFF",
        "spring.main.banner-mode=off"
})
@Import({RegistrationService.class, PasswordConfig.class, GlobalExceptionHandler.class,
        SecurityConfig.class, LoginAuthenticationProvider.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuthRateLimiter rateLimiter;

    @MockitoBean
    private UserRepository userRepository;

    private User savedUser;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            savedUser = invocation.getArgument(0);
            savedUser.setId(42L);
            return savedUser;
        });
    }

    @Test
    void register_success_returnsCreatedWithOnlyPublicFieldsAndSavesHash() throws Exception {
        String password = "Example8!";
        byte[] responseBytes = mockMvc.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson("student", "STUDENT@EXAMPLE.COM", password)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray();

        JsonNode response = objectMapper.readTree(responseBytes);
        assertEquals(3, response.size());
        assertEquals(42L, response.path("id").asLong());
        assertEquals("student", response.path("username").asText());
        assertEquals("student@example.com", response.path("email").asText());
        assertTrue(response.findValues("password").isEmpty(), "Password fields must be absent");
        assertTrue(response.findValues("passwordHash").isEmpty(), "Hash fields must be absent");
        assertTrue(passwordEncoder.matches(password, savedUser.getPassword()),
                "Only a verifiable BCrypt hash may be saved");
        String responseJson = response.toString();
        assertTrue(!responseJson.contains(password), "Responses must not echo raw passwords");
        assertTrue(!responseJson.contains(savedUser.getPassword()), "Responses must not contain hashes");
    }

    @Test
    void register_duplicateUsername_returnsConflict() throws Exception {
        when(userRepository.existsByUsernameIgnoreCase("Student")).thenReturn(true);

        assertRejected(registrationJson("Student", "student@example.com", "Example8!"), 409);
    }

    @Test
    void register_duplicateEmail_returnsConflict() throws Exception {
        when(userRepository.existsByEmailIgnoreCase("student@example.com")).thenReturn(true);

        assertRejected(registrationJson("student", "STUDENT@EXAMPLE.COM", "Example8!"), 409);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequests")
    void register_invalidFields_returnsBadRequest(String description, String username, String email, String password)
            throws Exception {
        assertRejected(registrationJson(username, email, password), 400);
        verifyNoInteractions(userRepository);
    }

    static Stream<Arguments> invalidRequests() {
        return Stream.of(
                Arguments.of("missing username", null, "student@example.com", "Example8!"),
                Arguments.of("blank username", " ", "student@example.com", "Example8!"),
                Arguments.of("missing email", "student", null, "Example8!"),
                Arguments.of("invalid email", "student", "invalid-email", "Example8!"),
                Arguments.of("blank email", "student", " ", "Example8!"),
                Arguments.of("missing password", "student", "student@example.com", null),
                Arguments.of("blank password", "student", "student@example.com", " ".repeat(8)),
                Arguments.of("short password", "student", "student@example.com", "short7!"),
                Arguments.of("overlong ASCII password", "student", "student@example.com", "a".repeat(73)),
                Arguments.of("overlong UTF-8 password", "student", "student@example.com", "\u754c".repeat(25))
        );
    }

    @Test
    void register_missingFields_returnsBadRequest() throws Exception {
        assertRejected("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8), 400);
        verifyNoInteractions(userRepository);
    }

    @Test
    void register_malformedPasswordField_returnsSafeErrorWithoutParserDetails() throws Exception {
        byte[] request = objectMapper.writeValueAsBytes(objectMapper.createObjectNode()
                .put("username", "student")
                .put("email", "student@example.com")
                .set("password", objectMapper.createObjectNode().put("value", "Synthetic-only-input")));

        byte[] responseBytes = mockMvc.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsByteArray();

        JsonNode response = objectMapper.readTree(responseBytes);
        assertEquals("Malformed request body or invalid field format", response.path("message").asText());
        assertTrue(!response.toString().contains("Synthetic-only-input"), "Errors must not echo input values");
        verifyNoInteractions(userRepository);
    }

    @Test
    void registrationRequest_passwordIsWriteOnly() throws Exception {
        RegistrationRequest request = objectMapper.readValue(
                registrationJson("student", "student@example.com", "Example8!"), RegistrationRequest.class);

        assertTrue("Example8!".equals(request.getPassword()), "Password input must be accepted");
        assertTrue(!objectMapper.valueToTree(request).has("password"), "Request DTO must not serialize passwords");
    }

    private byte[] registrationJson(String username, String email, String password) throws Exception {
        return objectMapper.writeValueAsBytes(objectMapper.createObjectNode()
                .put("username", username)
                .put("email", email)
                .put("password", password));
    }

    private void assertRejected(byte[] request, int expectedStatus) throws Exception {
        byte[] responseBytes = mockMvc.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsByteArray();

        JsonNode response = objectMapper.readTree(responseBytes);
        assertEquals(expectedStatus, response.path("status").asInt());
        assertTrue(response.path("message").isTextual());
        assertTrue(response.findValues("password").isEmpty(), "Errors must omit password fields");
        assertTrue(response.findValues("passwordHash").isEmpty(), "Errors must omit hash fields");
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }
}
