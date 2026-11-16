package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutLogUpdateRequest;
import com.gymtracker.dto.BodyWeightLogRequest;
import com.gymtracker.dto.NutritionLogRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.service.BodyWeightLogService;
import com.gymtracker.service.ExerciseSetService;
import com.gymtracker.service.NutritionLogService;
import com.gymtracker.service.UserService;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        UserController.class,
        WorkoutLogController.class,
        ExerciseSetController.class,
        NutritionLogController.class,
        BodyWeightLogController.class
}, properties = {
        "logging.level.root=OFF",
        "logging.level.org.springframework=OFF",
        "logging.level.com.gymtracker=OFF",
        "spring.main.banner-mode=off"
})
@Import(SecurityConfig.class)
class UserPasswordExposureTest {

    @MockBean
    private LoginAuthenticationProvider loginAuthenticationProvider;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserService userService;

    @MockBean
    private WorkoutLogService workoutLogService;

    @MockBean
    private ExerciseSetService exerciseSetService;

    @MockBean
    private NutritionLogService nutritionLogService;

    @MockBean
    private BodyWeightLogService bodyWeightLogService;

    private WorkoutLog workoutLog;
    private ExerciseSet exerciseSet;
    private NutritionLog nutritionLog;
    private BodyWeightLog bodyWeightLog;

    @BeforeEach
    void setUp() {
        // Synthetic in-memory data only; no database or real credentials are used.
        User user = new User(1L, "student", "student@example.com", UUID.randomUUID().toString());
        LocalDate date = LocalDate.of(2026, 10, 17);
        workoutLog = new WorkoutLog(10L, user, new Exercise(2L, "Bench Press", "Chest"), date);
        exerciseSet = new ExerciseSet(50L, workoutLog, 1, 23.5, 8);
        nutritionLog = new NutritionLog(20L, user, date, 2100.0, 120.0, 250.0, 70.0);
        bodyWeightLog = new BodyWeightLog(30L, user, date, 72.5);
        WorkoutResponse workoutResponse = new WorkoutResponse(workoutLog, exerciseSet);

        when(workoutLogService.getAllWorkoutLogs()).thenReturn(List.of(workoutLog));
        when(workoutLogService.getWorkoutLogById(10L)).thenReturn(workoutLog);
        when(workoutLogService.getWorkoutHistory()).thenReturn(List.of(workoutResponse));
        when(workoutLogService.submitWorkout(any(WorkoutLogRequest.class))).thenReturn(workoutResponse);
        when(workoutLogService.updateWorkoutLog(eq(10L), any(WorkoutLogUpdateRequest.class)))
                .thenReturn(workoutLog);

        when(exerciseSetService.getAllExerciseSets()).thenReturn(List.of(exerciseSet));
        when(exerciseSetService.getExerciseSetById(50L)).thenReturn(Optional.of(exerciseSet));
        when(exerciseSetService.createExerciseSet(any(ExerciseSet.class))).thenReturn(exerciseSet);
        when(exerciseSetService.updateExerciseSet(eq(50L), any(ExerciseSet.class)))
                .thenReturn(Optional.of(exerciseSet));

        when(nutritionLogService.getAllNutritionLogs()).thenReturn(List.of(nutritionLog));
        when(nutritionLogService.getNutritionLogById(20L)).thenReturn(nutritionLog);
        when(nutritionLogService.createNutritionLog(any(NutritionLogRequest.class))).thenReturn(nutritionLog);
        when(nutritionLogService.updateNutritionLog(eq(20L), any(NutritionLogRequest.class)))
                .thenReturn(nutritionLog);

        when(bodyWeightLogService.getAllBodyWeightLogs()).thenReturn(List.of(bodyWeightLog));
        when(bodyWeightLogService.getBodyWeightLogById(30L)).thenReturn(bodyWeightLog);
        when(bodyWeightLogService.createBodyWeightLog(any(BodyWeightLogRequest.class))).thenReturn(bodyWeightLog);
        when(bodyWeightLogService.updateBodyWeightLog(eq(30L), any(BodyWeightLogRequest.class)))
                .thenReturn(bodyWeightLog);
    }

    @ParameterizedTest(name = "{0} {1} omits passwords and preserves expected response fields")
    @MethodSource("userResponseEndpoints")
    void apiResponses_omitPasswordsAtEveryDepth(String method, String path, int expectedStatus)
            throws Exception {
        MockHttpServletRequestBuilder apiRequest = request(HttpMethod.valueOf(method), path).with(sessionUser()).with(csrf());
        if (!"GET".equals(method)) {
            apiRequest.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsBytes(requestBody(method, path)));
        }

        byte[] responseBytes = mockMvc.perform(apiRequest)
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode response = objectMapper.readTree(responseBytes);

        // Search recursively, including users repeated inside WorkoutResponse and its sets.
        assertTrue(response.findValues("password").isEmpty(),
                "API responses must omit password fields at every nesting level");
        if (path.startsWith("/api/nutrition-logs")) {
            JsonNode log = response.isArray() ? response.get(0) : response;
            assertEquals(6, log.size(), "Nutrition responses expose only the ID, date, and four nutrition values");
            assertEquals(20L, log.path("id").asLong());
            assertEquals("2026-10-17", log.path("logDate").asText());
            assertEquals(2100.0, log.path("calories").asDouble());
            assertEquals(120.0, log.path("protein").asDouble());
            assertEquals(250.0, log.path("carbs").asDouble());
            assertEquals(70.0, log.path("fat").asDouble());
            return;
        }
        List<JsonNode> users = response.findParents("username");
        assertTrue(!users.isEmpty(), "The response must still contain user details");
        for (JsonNode user : users) {
            assertEquals(1L, user.path("id").asLong());
            assertEquals("student", user.path("username").asText());
            assertEquals("student@example.com", user.path("email").asText());
        }
    }

    static Stream<Arguments> userResponseEndpoints() {
        return Stream.of(
                Arguments.of("GET", "/api/workout-logs", 200),
                Arguments.of("GET", "/api/workout-logs/10", 200),
                Arguments.of("GET", "/api/workout-logs/history", 200),
                Arguments.of("POST", "/api/workout-logs", 201),
                Arguments.of("PUT", "/api/workout-logs/10", 200),
                Arguments.of("GET", "/api/exercise-sets", 200),
                Arguments.of("GET", "/api/exercise-sets/50", 200),
                Arguments.of("POST", "/api/exercise-sets", 200),
                Arguments.of("PUT", "/api/exercise-sets/50", 200),
                Arguments.of("GET", "/api/nutrition-logs", 200),
                Arguments.of("GET", "/api/nutrition-logs/20", 200),
                Arguments.of("POST", "/api/nutrition-logs", 200),
                Arguments.of("PUT", "/api/nutrition-logs/20", 200),
                Arguments.of("GET", "/api/body-weight-logs", 200),
                Arguments.of("GET", "/api/body-weight-logs/30", 200),
                Arguments.of("POST", "/api/body-weight-logs", 201),
                Arguments.of("PUT", "/api/body-weight-logs/30", 200)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/users", "/api/users/1"})
    void userDirectory_isForbiddenInsteadOfExposingUserDetails(String path) throws Exception {
        mockMvc.perform(request(HttpMethod.GET, path).with(sessionUser()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(userService);
    }

    private Object requestBody(String method, String path) {
        if (path.startsWith("/api/workout-logs")) {
            return "POST".equals(method)
                    ? new WorkoutLogRequest(2L, workoutLog.getWorkoutDate(), 23.5, 8)
                    : new WorkoutLogUpdateRequest(workoutLog.getExercise().getId(), workoutLog.getWorkoutDate());
        }
        if (path.startsWith("/api/exercise-sets")) {
            return exerciseSet;
        }
        return path.startsWith("/api/nutrition-logs") ? nutritionLog : bodyWeightLog;
    }

    @Test
    void passwordInput_remainsAcceptedWithoutBeingSerializedBack() throws Exception {
        String syntheticPassword = UUID.randomUUID().toString();
        byte[] requestBytes = objectMapper.writeValueAsBytes(objectMapper.createObjectNode()
                .put("id", 1L)
                .put("username", "student")
                .put("email", "student@example.com")
                .put("password", syntheticPassword));

        User user = objectMapper.readValue(requestBytes, User.class);

        assertTrue(syntheticPassword.equals(user.getPassword()), "Password input must remain accepted");
        JsonNode response = objectMapper.valueToTree(user);
        assertTrue(!response.has("password"), "Password input must never be serialized back");
        assertEquals(1L, response.path("id").asLong());
        assertEquals("student", response.path("username").asText());
        assertEquals("student@example.com", response.path("email").asText());
    }
}
