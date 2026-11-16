package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(WorkoutLogController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
class WorkoutLogControllerTest {

    @MockBean
    private LoginAuthenticationProvider loginAuthenticationProvider;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private WorkoutLogService workoutLogService;

    @Test
    void createWorkoutLog_success_returnsCreated() throws Exception {
        User user = new User(1L, "john", "john@example.com", "pass");
        Exercise exercise = new Exercise(2L, "Deadlift", "Back");
        LocalDate date = LocalDate.of(2026, 10, 10);
        WorkoutLog workoutLog = new WorkoutLog(100L, user, exercise, date);
        ExerciseSet exerciseSet = new ExerciseSet(50L, workoutLog, 1, 100.0, 5);

        WorkoutResponse response = new WorkoutResponse(workoutLog, exerciseSet);
        when(workoutLogService.submitWorkout(any(WorkoutLogRequest.class))).thenReturn(response);

        WorkoutLogRequest request = new WorkoutLogRequest(2L, date, 100.0, 5);

        mockMvc.perform(post("/api/workout-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.workoutDate").value("2026-10-10"))
                .andExpect(jsonPath("$.weight").value(100.0))
                .andExpect(jsonPath("$.reps").value(5))
                .andExpect(jsonPath("$.setNumber").value(1))
                .andExpect(jsonPath("$.exercise.id").value(2))
                .andExpect(jsonPath("$.exercise.name").value("Deadlift"));
    }

    @Test
    void createWorkoutLog_missingUser_returnsNotFound() throws Exception {
        when(workoutLogService.submitWorkout(any(WorkoutLogRequest.class)))
                .thenThrow(new ResourceNotFoundException("User not found with id: 1"));

        WorkoutLogRequest request = new WorkoutLogRequest(2L, LocalDate.of(2026, 10, 10), 100.0, 5);

        mockMvc.perform(post("/api/workout-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("User not found with id: 1"));
    }

    @Test
    void createWorkoutLog_missingExercise_returnsNotFound() throws Exception {
        when(workoutLogService.submitWorkout(any(WorkoutLogRequest.class)))
                .thenThrow(new ResourceNotFoundException("Exercise not found with id: 2"));

        WorkoutLogRequest request = new WorkoutLogRequest(2L, LocalDate.of(2026, 10, 10), 100.0, 5);

        mockMvc.perform(post("/api/workout-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Exercise not found with id: 2"));
    }

    @Test
    void createWorkoutLog_invalidInput_returnsBadRequest() throws Exception {
        when(workoutLogService.submitWorkout(any(WorkoutLogRequest.class)))
                .thenThrow(new BadRequestException("Exercise ID is required"));

        WorkoutLogRequest request = new WorkoutLogRequest(null, LocalDate.of(2026, 10, 10), 100.0, 5);

        mockMvc.perform(post("/api/workout-logs").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Exercise ID is required"));
    }

    @Test
    void getAllWorkoutLogs_returnsOk() throws Exception {
        when(workoutLogService.getAllWorkoutLogs()).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/workout-logs").with(sessionUser()))
                .andExpect(status().isOk());
    }

    @Test
    void getWorkoutLogById_returnsOk() throws Exception {
        WorkoutLog workoutLog = new WorkoutLog(100L, null, null, LocalDate.now());
        when(workoutLogService.getWorkoutLogById(100L)).thenReturn(Optional.of(workoutLog));

        mockMvc.perform(get("/api/workout-logs/100").with(sessionUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    void updateWorkoutLog_returnsOk() throws Exception {
        WorkoutLog workoutLog = new WorkoutLog(100L, null, null, LocalDate.now());
        when(workoutLogService.updateWorkoutLog(eq(100L), any(WorkoutLog.class))).thenReturn(Optional.of(workoutLog));

        mockMvc.perform(put("/api/workout-logs/100").with(sessionUser()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(workoutLog)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    void deleteWorkoutLog_returnsNoContent() throws Exception {
        when(workoutLogService.deleteWorkoutLog(100L)).thenReturn(true);

        mockMvc.perform(delete("/api/workout-logs/100").with(sessionUser()).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void getWorkoutHistory_returnsOk() throws Exception {
        Exercise exercise = new Exercise(2L, "Squat", "Legs");
        WorkoutLog workoutLog = new WorkoutLog(10L, null, exercise, LocalDate.of(2026, 10, 10));
        ExerciseSet exerciseSet = new ExerciseSet(20L, workoutLog, 1, 120.0, 8);
        WorkoutResponse response = new WorkoutResponse(workoutLog, exerciseSet);

        when(workoutLogService.getWorkoutHistory()).thenReturn(java.util.List.of(response));

        mockMvc.perform(get("/api/workout-logs/history").with(sessionUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].exerciseName").value("Squat"))
                .andExpect(jsonPath("$[0].workoutDate").value("2026-10-10"))
                .andExpect(jsonPath("$[0].weight").value(120.0))
                .andExpect(jsonPath("$[0].reps").value(8));
    }
}
