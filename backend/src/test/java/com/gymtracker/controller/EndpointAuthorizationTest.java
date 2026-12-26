package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.service.BodyWeightLogService;
import com.gymtracker.service.ExerciseService;
import com.gymtracker.service.ExerciseSetService;
import com.gymtracker.service.NutritionLogService;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real controllers and security filters; mocked services keep these tests independent of MySQL. */
@WebMvcTest(
        controllers = {WorkoutLogController.class, ExerciseSetController.class, NutritionLogController.class,
                BodyWeightLogController.class, ExerciseController.class},
        properties = "gym.security.cors.allowed-origins=http://localhost:5173")
@Import(SecurityConfig.class)
class EndpointAuthorizationTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;
    @MockitoBean private WorkoutLogService workouts;
    @MockitoBean private ExerciseSetService sets;
    @MockitoBean private NutritionLogService nutrition;
    @MockitoBean private BodyWeightLogService weights;
    @MockitoBean private ExerciseService exercises;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/workout-logs", "/api/workout-logs/1", "/api/workout-logs/history",
            "/api/exercise-sets", "/api/exercise-sets/1",
            "/api/nutrition-logs", "/api/nutrition-logs/1",
            "/api/body-weight-logs", "/api/body-weight-logs/1",
            "/api/exercises/1/progress"
    })
    void privateReadsRequireAuthenticationAndAcceptSessionUser(String path) throws Exception {
        mvc.perform(get(path).accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
        verifyNoInteractions(workouts, sets, nutrition, weights, exercises);

        // Controllers project entities to explicit response DTOs.
        if (path.equals("/api/nutrition-logs/1")) {
            when(nutrition.getNutritionLogById(1L)).thenReturn(new NutritionLog());
        } else if (path.equals("/api/body-weight-logs/1")) {
            when(weights.getBodyWeightLogById(1L)).thenReturn(new com.gymtracker.model.BodyWeightLog());
        } else if (path.equals("/api/workout-logs/1")) {
            when(workouts.getWorkoutLogById(1L)).thenReturn(new com.gymtracker.model.WorkoutLog());
        } else if (path.equals("/api/exercise-sets/1")) {
            when(sets.getExerciseSetById(1L)).thenReturn(new com.gymtracker.model.ExerciseSet());
        }
        mvc.perform(get(path).with(sessionUser())).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/workout-logs", "PUT, /api/workout-logs/1", "DELETE, /api/workout-logs/1",
            "POST, /api/exercise-sets", "PUT, /api/exercise-sets/1", "DELETE, /api/exercise-sets/1",
            "POST, /api/nutrition-logs", "PUT, /api/nutrition-logs/1", "DELETE, /api/nutrition-logs/1",
            "POST, /api/body-weight-logs", "PUT, /api/body-weight-logs/1", "DELETE, /api/body-weight-logs/1"
    })
    void privateWritesRequireBothAuthenticationAndCsrf(String method, String path) throws Exception {
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        mvc.perform(request(httpMethod, path).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401));

        mvc.perform(request(httpMethod, path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(request(httpMethod, path).with(csrf().useInvalidToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(request(httpMethod, path).with(sessionUser())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(workouts, sets, nutrition, weights);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/exercises", "/api/exercises/1"})
    void catalogReadsRemainPublic(String path) throws Exception {
        Exercise exercise = new Exercise(1L, "Squat", "Legs");
        when(exercises.getAllExercises()).thenReturn(List.of(exercise));
        when(exercises.getExerciseById(1L)).thenReturn(Optional.of(exercise));

        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Squat")));
        verifyNoInteractions(sets);
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/exercises", "POST, /api/exercises/1",
            "PUT, /api/exercises", "PUT, /api/exercises/1",
            "DELETE, /api/exercises", "DELETE, /api/exercises/1"
    })
    void ordinaryUsersCannotModifySharedCatalogEvenWithValidCsrf(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path).with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(exercises);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/users", "/api/users/1"})
    void ordinaryUsersCannotBrowseUserDirectory(String path) throws Exception {
        mvc.perform(get(path).with(sessionUser())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/unlisted", "/api/auth/unlisted", "/api/exercises/1/unknown",
            "/api/exercises/1/progress/extra", "/api/exercises/1/progress/"
    })
    void unmatchedPathsAreDeniedByDefault(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(sessionUser())).andExpect(status().isForbidden());
        verifyNoInteractions(workouts, sets, nutrition, weights, exercises);
    }

    @ParameterizedTest
    @CsvSource({"POST, /api/auth/csrf", "GET, /api/auth/login", "PUT, /api/auth/me",
            "PUT, /api/exercises/1/progress"})
    void publicAndProgressRulesDoNotPermitOtherMethods(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path).with(sessionUser()).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void authenticatedDeletesReachAllPrivateControllersWithValidCsrf() throws Exception {
        for (String family : List.of("workout-logs", "exercise-sets", "nutrition-logs", "body-weight-logs")) {
            mvc.perform(delete("/api/" + family + "/1").with(sessionUser()).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        verify(workouts).deleteWorkoutLog(1L);
        verify(sets).deleteExerciseSet(1L);
        verify(nutrition).deleteNutritionLog(1L);
        verify(weights).deleteBodyWeightLog(1L);
    }

    @Test
    void privateEndpointPreflightIsHandledBeforeAuthentication() throws Exception {
        mvc.perform(options("/api/workout-logs").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-csrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/workout-logs").header("Origin", "https://untrusted.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(workouts);
    }
}
