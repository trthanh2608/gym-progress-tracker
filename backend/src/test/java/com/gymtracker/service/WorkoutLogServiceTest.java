package com.gymtracker.service;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkoutLogServiceTest {

    @Mock
    private WorkoutLogRepository workoutLogRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ExerciseRepository exerciseRepository;

    @Mock
    private ExerciseSetRepository exerciseSetRepository;

    @InjectMocks
    private WorkoutLogService workoutLogService;

    private User sampleUser;
    private Exercise sampleExercise;

    @BeforeEach
    void setUp() {
        sampleUser = new User(1L, "john", "john@example.com", "password");
        sampleExercise = new Exercise(10L, "Bench Press", "Chest");
    }

    @Test
    void submitWorkout_success() {
        LocalDate now = LocalDate.now();
        WorkoutLogRequest request = new WorkoutLogRequest(10L, now, 80.0, 10);

        WorkoutLog savedLog = new WorkoutLog(100L, sampleUser, sampleExercise, now);
        ExerciseSet savedSet = new ExerciseSet(50L, savedLog, 1, 80.0, 10);

        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(exerciseRepository.findById(10L)).thenReturn(Optional.of(sampleExercise));
        when(workoutLogRepository.save(any(WorkoutLog.class))).thenReturn(savedLog);
        when(exerciseSetRepository.save(any(ExerciseSet.class))).thenReturn(savedSet);

        WorkoutResponse response = workoutLogService.submitWorkout(request);

        assertNotNull(response);
        assertEquals(100L, response.getId());
        assertEquals(now, response.getWorkoutDate());
        assertEquals(80.0, response.getWeight());
        assertEquals(10, response.getReps());
        assertEquals(1, response.getSetNumber());
        assertEquals("Bench Press", response.getExercise().getName());

        ArgumentCaptor<ExerciseSet> setCaptor = ArgumentCaptor.forClass(ExerciseSet.class);
        verify(exerciseSetRepository).save(setCaptor.capture());
        ExerciseSet capturedSet = setCaptor.getValue();
        assertEquals(1, capturedSet.getSetNumber());
        assertEquals(80.0, capturedSet.getWeight());
        assertEquals(10, capturedSet.getReps());
    }

    @Test
    void submitWorkout_userNotFound_throwsResourceNotFoundException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, LocalDate.now(), 80.0, 10);
        when(userRepository.findById(1L)).thenReturn(Optional.empty());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, () ->
                workoutLogService.submitWorkout(request));

        assertEquals("User not found with id: 1", ex.getMessage());
        verify(exerciseRepository, never()).findById(any());
        verify(workoutLogRepository, never()).save(any());
    }

    @Test
    void submitWorkout_exerciseNotFound_throwsResourceNotFoundException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, LocalDate.now(), 80.0, 10);
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(exerciseRepository.findById(10L)).thenReturn(Optional.empty());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, () ->
                workoutLogService.submitWorkout(request));

        assertEquals("Exercise not found with id: 10", ex.getMessage());
        verify(workoutLogRepository, never()).save(any());
    }

    @Test
    void submitWorkout_missingExerciseId_throwsBadRequestException() {
        WorkoutLogRequest request = new WorkoutLogRequest(null, LocalDate.now(), 80.0, 10);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(request));
        assertEquals("Exercise ID is required", ex.getMessage());
    }

    @Test
    void submitWorkout_missingWorkoutDate_throwsBadRequestException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, null, 80.0, 10);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(request));
        assertEquals("Workout date is required", ex.getMessage());
    }

    @Test
    void submitWorkout_missingWeight_throwsBadRequestException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, LocalDate.now(), null, 10);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(request));
        assertEquals("Weight is required", ex.getMessage());
    }

    @Test
    void submitWorkout_negativeWeight_throwsBadRequestException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, LocalDate.now(), -5.0, 10);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(request));
        assertEquals("Weight must be greater than or equal to 0", ex.getMessage());
    }

    @Test
    void submitWorkout_zeroReps_throwsBadRequestException() {
        WorkoutLogRequest request = new WorkoutLogRequest(10L, LocalDate.now(), 50.0, 0);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(request));
        assertEquals("Reps must be greater than 0", ex.getMessage());
    }

    @Test
    void submitWorkout_nullRequest_throwsBadRequestException() {
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                workoutLogService.submitWorkout(null));
        assertEquals("Request body cannot be null", ex.getMessage());
    }

    @Test
    void getWorkoutHistory_returnsList() {
        LocalDate date = LocalDate.of(2026, 10, 10);
        WorkoutLog log = new WorkoutLog(1L, sampleUser, sampleExercise, date);
        ExerciseSet set = new ExerciseSet(2L, log, 1, 75.0, 12);

        when(exerciseSetRepository.findAll()).thenReturn(java.util.List.of(set));

        java.util.List<WorkoutResponse> history = workoutLogService.getWorkoutHistory();

        assertEquals(1, history.size());
        assertEquals("Bench Press", history.get(0).getExerciseName());
        assertEquals(date, history.get(0).getWorkoutDate());
        assertEquals(75.0, history.get(0).getWeight());
        assertEquals(12, history.get(0).getReps());
    }
}
