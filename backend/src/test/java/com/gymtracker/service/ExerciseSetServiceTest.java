package com.gymtracker.service;

import com.gymtracker.exception.BadRequestException;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExerciseSetServiceTest {

    @Mock
    private ExerciseSetRepository exerciseSetRepository;

    @InjectMocks
    private ExerciseSetService exerciseSetService;

    private WorkoutLog originalWorkoutLog;
    private ExerciseSet existingSet;

    @BeforeEach
    void setUp() {
        originalWorkoutLog = new WorkoutLog(10L, null, null, LocalDate.of(2026, 10, 17));
        existingSet = new ExerciseSet(50L, originalWorkoutLog, 1, 20.0, 10);
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 23.5})
    void updateExerciseSet_validWeight_updatesEditableFields(double weight) {
        ExerciseSet update = new ExerciseSet(null, 2, weight, 8);
        when(exerciseSetRepository.findById(50L)).thenReturn(Optional.of(existingSet));
        when(exerciseSetRepository.save(existingSet)).thenReturn(existingSet);

        ExerciseSet result = exerciseSetService.updateExerciseSet(50L, update).orElseThrow();

        assertSame(existingSet, result);
        assertEquals(50L, result.getId());
        assertEquals(weight, result.getWeight());
        assertEquals(8, result.getReps());
        assertEquals(2, result.getSetNumber());
        assertSame(originalWorkoutLog, result.getWorkoutLog());
        verify(exerciseSetRepository).save(existingSet);
    }

    @ParameterizedTest
    @MethodSource("workoutLogInputs")
    void updateExerciseSet_alwaysPreservesOriginalWorkoutLog(WorkoutLog suppliedWorkoutLog) {
        ExerciseSet update = new ExerciseSet(999L, suppliedWorkoutLog, 2, 23.5, 8);
        when(exerciseSetRepository.findById(50L)).thenReturn(Optional.of(existingSet));
        when(exerciseSetRepository.save(existingSet)).thenReturn(existingSet);

        ExerciseSet result = exerciseSetService.updateExerciseSet(50L, update).orElseThrow();

        assertSame(originalWorkoutLog, result.getWorkoutLog());
        assertEquals(10L, result.getWorkoutLog().getId());
        assertEquals(50L, result.getId());
        assertEquals(23.5, result.getWeight());
        verify(exerciseSetRepository).save(existingSet);
    }

    static Stream<Arguments> workoutLogInputs() {
        return Stream.of(
                Arguments.of((WorkoutLog) null),
                Arguments.of(new WorkoutLog(10L, null, null, null)),
                Arguments.of(new WorkoutLog(999L, null, null, null))
        );
    }

    @ParameterizedTest
    @MethodSource("invalidUpdates")
    void updateExerciseSet_invalidFields_rejectsWithoutChangingExistingSet(
            Double weight, Integer reps, Integer setNumber, String expectedMessage) {
        ExerciseSet update = new ExerciseSet(null, setNumber, weight, reps);
        when(exerciseSetRepository.findById(50L)).thenReturn(Optional.of(existingSet));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> exerciseSetService.updateExerciseSet(50L, update));

        assertEquals(expectedMessage, exception.getMessage());
        assertSame(originalWorkoutLog, existingSet.getWorkoutLog());
        assertEquals(20.0, existingSet.getWeight());
        assertEquals(10, existingSet.getReps());
        assertEquals(1, existingSet.getSetNumber());
        verify(exerciseSetRepository, never()).save(any(ExerciseSet.class));
    }

    static Stream<Arguments> invalidUpdates() {
        String invalidWeight = "Weight must be a finite number greater than or equal to 0";
        return Stream.of(
                Arguments.of(null, 8, 2, "Weight is required"),
                Arguments.of(-0.5, 8, 2, invalidWeight),
                Arguments.of(Double.NaN, 8, 2, invalidWeight),
                Arguments.of(Double.POSITIVE_INFINITY, 8, 2, invalidWeight),
                Arguments.of(Double.NEGATIVE_INFINITY, 8, 2, invalidWeight),
                Arguments.of(23.5, null, 2, "Reps is required"),
                Arguments.of(23.5, 0, 2, "Reps must be greater than 0"),
                Arguments.of(23.5, -1, 2, "Reps must be greater than 0"),
                Arguments.of(23.5, 8, null, "Set number is required"),
                Arguments.of(23.5, 8, 0, "Set number must be greater than 0"),
                Arguments.of(23.5, 8, -1, "Set number must be greater than 0")
        );
    }

    @Test
    void updateExerciseSet_nullRequest_rejectsWithoutSaving() {
        when(exerciseSetRepository.findById(50L)).thenReturn(Optional.of(existingSet));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> exerciseSetService.updateExerciseSet(50L, null));

        assertEquals("Request body cannot be null", exception.getMessage());
        verify(exerciseSetRepository, never()).save(any(ExerciseSet.class));
    }

    @Test
    void updateExerciseSet_nonexistentSet_returnsEmptyWithoutSaving() {
        when(exerciseSetRepository.findById(404L)).thenReturn(Optional.empty());

        Optional<ExerciseSet> result = exerciseSetService.updateExerciseSet(
                404L, new ExerciseSet(null, 2, 23.5, 8));

        assertTrue(result.isEmpty());
        verify(exerciseSetRepository, never()).save(any(ExerciseSet.class));
    }
}
