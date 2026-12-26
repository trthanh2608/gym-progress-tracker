package com.gymtracker.exception;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.controller.WorkoutLogController;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.RegistrationService;
import com.gymtracker.service.WorkoutLogService;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ErrorProperties;
import org.springframework.boot.autoconfigure.web.servlet.error.BasicErrorController;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.web.servlet.error.DefaultErrorAttributes;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({WorkoutLogController.class, AuthController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class GlobalExceptionHandlerTest {

    private static final SessionUser USER = new SessionUser(41L, "alice", "alice@example.com");

    @Autowired private MockMvc mvc;
    @MockitoBean private WorkoutLogService workoutLogService;
    @MockitoBean private RegistrationService registrationService;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;

    @Test
    void illegalArgumentExceptionReturnsSanitized400WithoutInternalMessage() throws Exception {
        String internalMessage = "org.hibernate.QueryException: secret_internal_column at /srv/db";
        when(workoutLogService.getAllWorkoutLogs(any(), any(), any())).thenThrow(new IllegalArgumentException(internalMessage));

        MvcResult result = mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"status\":400,\"message\":\"Invalid request\",\"error\":\"Invalid request\"}", true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains(internalMessage));
        assertFalse(body.contains("secret_internal_column"));
        assertFalse(body.contains("hibernate"));
        assertFalse(body.contains("IllegalArgumentException"));
    }

    @Test
    void typeMismatchExceptionReturnsSanitized400WithoutRejectedValue() throws Exception {
        String rejectedValue = "secret-bad-id-value";

        MvcResult result = mvc.perform(get("/api/workout-logs/{id}", rejectedValue).with(sessionUser(USER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"status\":400,\"message\":\"Invalid request parameter\",\"error\":\"Invalid request parameter\"}",
                        true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains(rejectedValue));
        assertFalse(body.contains("NumberFormatException"));
        assertFalse(body.contains("Long"));
        assertFalse(body.contains("MethodArgumentTypeMismatchException"));
    }

    @Test
    void customExceptionsAndKnownValidationMappingsRemainIntact() throws Exception {
        when(workoutLogService.getAllWorkoutLogs(any(), any(), any()))
                .thenThrow(new BadRequestException("Weight must be a finite number greater than or equal to 0"))
                .thenThrow(new ResourceNotFoundException("Workout log not found"))
                .thenThrow(new ConflictException("Workout cannot be deleted while dependent records exist"))
                .thenThrow(new RegistrationUnavailableException())
                .thenThrow(new BadCredentialsException("Internal LDAP bind failure detail"));

        mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"status\":400,\"message\":\"Weight must be a finite number greater than or equal to 0\","
                                + "\"error\":\"Weight must be a finite number greater than or equal to 0\"}",
                        true));

        mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isNotFound())
                .andExpect(content().json(
                        "{\"status\":404,\"message\":\"Workout log not found\",\"error\":\"Workout log not found\"}",
                        true));

        mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isConflict())
                .andExpect(content().json(
                        "{\"status\":409,\"message\":\"Workout cannot be deleted while dependent records exist\","
                                + "\"error\":\"Workout cannot be deleted while dependent records exist\"}",
                        true));

        mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isInternalServerError())
                .andExpect(content().json(
                        "{\"status\":500,\"message\":\"Registration is temporarily unavailable\","
                                + "\"error\":\"Registration is temporarily unavailable\"}",
                        true));

        MvcResult badCredentialsResult = mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json(
                        "{\"status\":401,\"message\":\"Invalid username or password\","
                                + "\"error\":\"Invalid username or password\"}",
                        true))
                .andReturn();
        assertFalse(badCredentialsResult.getResponse().getContentAsString().contains("LDAP"));

        mvc.perform(post("/api/workout-logs")
                        .with(sessionUser(USER))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exerciseId\":\"not-a-number\""))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"status\":400,\"message\":\"Malformed request body or invalid field format\","
                                + "\"error\":\"Malformed request body or invalid field format\"}",
                        true));
    }

    @Test
    void authenticationAndAccessDeniedHandlingRemainUnchanged() throws Exception {
        mvc.perform(get("/api/workout-logs"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json(
                        "{\"status\":401,\"message\":\"Authentication required\",\"error\":\"Authentication required\"}",
                        true));

        when(workoutLogService.getAllWorkoutLogs(any(), any(), any()))
                .thenThrow(new AuthenticationCredentialsNotFoundException("Missing session principal"));

        mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json(
                        "{\"status\":401,\"message\":\"Authentication required\",\"error\":\"Authentication required\"}",
                        true));

        mvc.perform(post("/api/workout-logs")
                        .with(sessionUser(USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(content().json(
                        "{\"status\":403,\"message\":\"Access denied or invalid CSRF token\","
                                + "\"error\":\"Access denied or invalid CSRF token\"}",
                        true));

        mvc.perform(get("/api/users").with(sessionUser(USER)))
                .andExpect(status().isForbidden())
                .andExpect(content().json(
                        "{\"status\":403,\"message\":\"Access denied or invalid CSRF token\","
                                + "\"error\":\"Access denied or invalid CSRF token\"}",
                        true));
    }

    @Test
    void methodArgumentNotValidExceptionReturnsSanitized400WithoutRejectedValues() throws Exception {
        String rejectedPassword = "secret-rejected-password-" + "x".repeat(60);
        String payload = "{\"username\":\"\",\"password\":\"" + rejectedPassword + "\"}";

        MvcResult result = mvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"status\":400,"
                                + "\"message\":\"Password must not exceed 72 UTF-8 bytes; Username is required\","
                                + "\"error\":\"Password must not exceed 72 UTF-8 bytes; Username is required\"}",
                        true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("secret-rejected-password-"));
        assertFalse(body.contains("BindingResult"));
        assertFalse(body.contains("FieldError"));
        assertFalse(body.contains("LoginRequest"));
        assertFalse(body.contains("MethodArgumentNotValidException"));
    }

    @Test
    void frameworkHttpErrorsPreserveIntendedStatuses() throws Exception {
        mvc.perform(patch("/api/workout-logs").with(sessionUser(USER)).with(csrf()))
                .andExpect(status().isMethodNotAllowed());

        mvc.perform(post("/api/workout-logs")
                        .with(sessionUser(USER))
                        .with(csrf())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text payload"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void unexpectedRuntimeExceptionPropagatesFromMvcAndPrivateProdErrorPropertiesSuppressDetails() throws Exception {
        // Scope note:
        // 1. MockMvc verifies the unexpected RuntimeException is not coerced into HTTP 400 by GlobalExceptionHandler.
        // 2. The manually constructed BasicErrorController verifies that application-private-prod.yml ErrorProperties
        //    suppress sensitive error attributes (message, trace, exception).
        // 3. This does NOT prove that a real Servlet /error dispatch passes through the full SecurityFilterChain.
        RuntimeException internalFailure = new RuntimeException("jdbc:mysql://internal-host/secret_schema leak");
        when(workoutLogService.getAllWorkoutLogs(any(), any(), any())).thenThrow(internalFailure);

        MvcResult result = mvc.perform(get("/api/workout-logs").with(sessionUser(USER)))
                .andExpect(status().isInternalServerError())
                .andExpect(content().json(
                        "{\"status\":500,\"message\":\"An unexpected error occurred\","
                                + "\"error\":\"An unexpected error occurred\"}",
                        true))
                .andReturn();
        String responseBody = result.getResponse().getContentAsString();
        assertFalse(responseBody.contains("jdbc:mysql"));
        assertFalse(responseBody.contains("secret_schema"));
        assertFalse(responseBody.contains("RuntimeException"));

        List<PropertySource<?>> loaded = new YamlPropertySourceLoader()
                .load("application-private-prod", new ClassPathResource("application-private-prod.yml"));
        MockEnvironment env = new MockEnvironment();
        loaded.forEach(ps -> env.getPropertySources().addLast(ps));

        ErrorProperties errorProperties = Binder.get(env).bindOrCreate("server.error", ErrorProperties.class);
        assertEquals(ErrorProperties.IncludeAttribute.NEVER, errorProperties.getIncludeMessage());
        assertEquals(ErrorProperties.IncludeAttribute.NEVER, errorProperties.getIncludeBindingErrors());
        assertEquals(ErrorProperties.IncludeAttribute.NEVER, errorProperties.getIncludeStacktrace());
        assertFalse(errorProperties.isIncludeException());

        DefaultErrorAttributes errorAttributes = new DefaultErrorAttributes();
        BasicErrorController basicErrorController = new BasicErrorController(errorAttributes, errorProperties);
        MockHttpServletRequest errorRequest = new MockHttpServletRequest();
        errorRequest.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 500);
        errorRequest.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/workout-logs");
        errorRequest.setAttribute(RequestDispatcher.ERROR_EXCEPTION, internalFailure);
        errorAttributes.resolveException(errorRequest, new MockHttpServletResponse(), null, internalFailure);

        ResponseEntity<Map<String, Object>> response = basicErrorController.error(errorRequest);
        assertEquals(500, response.getStatusCode().value());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals(500, body.get("status"));
        assertFalse(body.containsKey("message"));
        assertFalse(body.containsKey("trace"));
        assertFalse(body.containsKey("exception"));
        String serialized = body.toString();
        assertFalse(serialized.contains("jdbc:mysql"));
        assertFalse(serialized.contains("secret_schema"));
        assertFalse(serialized.contains("RuntimeException"));
    }
}
