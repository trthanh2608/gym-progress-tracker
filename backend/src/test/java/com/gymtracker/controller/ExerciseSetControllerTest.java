package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.service.ExerciseSetService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExerciseSetController.class)
@Import({ExerciseSetService.class, GlobalExceptionHandler.class, SecurityConfig.class})
class ExerciseSetControllerTest {

    @MockBean
    private LoginAuthenticationProvider loginAuthenticationProvider;

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ExerciseSetRepository exerciseSetRepository;

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":null}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":{\"id\":10}}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":{\"id\":999}}"
    })
    void updateExerciseSet_validJson_preservesWorkoutLogAndReturnsDecimalWeight(String requestBody)
            throws Exception {
        WorkoutLog workoutLog = new WorkoutLog(10L, null, null, LocalDate.of(2026, 10, 17));
        ExerciseSet existingSet = new ExerciseSet(50L, workoutLog, 1, 20.0, 10);
        when(exerciseSetRepository.findById(50L)).thenReturn(Optional.of(existingSet));
        when(exerciseSetRepository.save(existingSet)).thenReturn(existingSet);

        mockMvc.perform(put("/api/exercise-sets/50").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.weight").value(23.5))
                .andExpect(jsonPath("$.reps").value(8))
                .andExpect(jsonPath("$.setNumber").value(2))
                .andExpect(jsonPath("$.workoutLog.id").value(10))
                .andExpect(jsonPath("$.workoutLog.workoutDate").value("2026-10-17"));

        assertSame(workoutLog, existingSet.getWorkoutLog());
        verify(exerciseSetRepository).save(existingSet);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"weight\":-0.5,\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":0,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":0}",
            "{\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":8}"
    })
    void updateExerciseSet_invalidJson_returnsBadRequestWithoutSaving(String requestBody)
            throws Exception {
        when(exerciseSetRepository.findById(50L))
                .thenReturn(Optional.of(new ExerciseSet(null, 1, 20.0, 10)));

        mockMvc.perform(put("/api/exercise-sets/50").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty());

        verify(exerciseSetRepository, never()).save(any(ExerciseSet.class));
    }

    @Test
    void updateExerciseSet_nonexistentSet_returnsNotFoundWithoutSaving() throws Exception {
        when(exerciseSetRepository.findById(404L)).thenReturn(Optional.empty());

        mockMvc.perform(put("/api/exercise-sets/404").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weight\":23.5,\"reps\":8,\"setNumber\":2}"))
                .andExpect(status().isNotFound());

        verify(exerciseSetRepository, never()).save(any(ExerciseSet.class));
    }
}
