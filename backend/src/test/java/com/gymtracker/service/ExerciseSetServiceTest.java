package com.gymtracker.service;

import com.gymtracker.dto.ExerciseSetCreateRequest;
import com.gymtracker.dto.ExerciseSetUpdateRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.SessionUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExerciseSetServiceTest {

    private static final SessionUser OWNER = new SessionUser(11L, "alice", "alice@example.test");

    @Mock
    private ExerciseSetRepository exerciseSetRepository;

    @Mock
    private WorkoutLogRepository workoutLogRepository;

    @InjectMocks
    private ExerciseSetService exerciseSetService;

    private WorkoutLog originalWorkoutLog;
    private ExerciseSet existingSet;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(authenticated(OWNER));
        User owner = new User(OWNER.id(), OWNER.username(), OWNER.email(), "test-hash");
        originalWorkoutLog = new WorkoutLog(10L, owner, null, LocalDate.of(2026, 10, 17));
        existingSet = new ExerciseSet(50L, originalWorkoutLog, 1, 20.0, 10);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 23.5})
    void updateExerciseSet_validWeight_updatesEditableFields(double weight) {
        ExerciseSetUpdateRequest update = new ExerciseSetUpdateRequest(2, weight, 8);
        stubParentFirstLock(50L, originalWorkoutLog, existingSet);
        when(exerciseSetRepository.saveAndFlush(existingSet)).thenReturn(existingSet);

        ExerciseSet result = exerciseSetService.updateExerciseSet(50L, update);

        assertSame(existingSet, result);
        assertEquals(50L, result.getId());
        assertEquals(weight, result.getWeight());
        assertEquals(8, result.getReps());
        assertEquals(2, result.getSetNumber());
        assertSame(originalWorkoutLog, result.getWorkoutLog());
        verify(exerciseSetRepository).saveAndFlush(existingSet);
    }

    @Test
    void updateExerciseSet_acquiresParentLockBeforeChildAndChecksDuplicateUnderLock() {
        ExerciseSetUpdateRequest update = new ExerciseSetUpdateRequest(2, 23.5, 8);
        stubParentFirstLock(50L, originalWorkoutLog, existingSet);
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(10L, 2, 50L)).thenReturn(false);
        when(exerciseSetRepository.saveAndFlush(existingSet)).thenReturn(existingSet);

        exerciseSetService.updateExerciseSet(50L, update);

        InOrder order = inOrder(exerciseSetRepository, workoutLogRepository);
        order.verify(exerciseSetRepository).findOwnedWorkoutLogId(50L, OWNER.id());
        order.verify(workoutLogRepository).findOwnedForUpdate(10L, OWNER.id());
        order.verify(exerciseSetRepository).findOwnedForUpdate(50L, OWNER.id());
        order.verify(exerciseSetRepository).existsByWorkoutLog_IdAndSetNumberAndIdNot(10L, 2, 50L);
        order.verify(exerciseSetRepository).saveAndFlush(existingSet);
    }

    @ParameterizedTest
    @MethodSource("invalidUpdates")
    void updateExerciseSet_invalidFields_rejectsWithoutChangingExistingSet(
            Double weight, Integer reps, Integer setNumber, String expectedMessage) {
        ExerciseSetUpdateRequest update = new ExerciseSetUpdateRequest(setNumber, weight, reps);
        stubParentFirstLock(50L, originalWorkoutLog, existingSet);

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> exerciseSetService.updateExerciseSet(50L, update));

        assertEquals(expectedMessage, exception.getMessage());
        assertSame(originalWorkoutLog, existingSet.getWorkoutLog());
        assertEquals(20.0, existingSet.getWeight());
        assertEquals(10, existingSet.getReps());
        assertEquals(1, existingSet.getSetNumber());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    static Stream<Arguments> invalidUpdates() {
        String invalidWeight = "Weight must be a finite number between 0 and 2000";
        String invalidReps = "Reps must be between 1 and 10000";
        String invalidSetNumber = "Set number must be between 1 and 1000";
        return Stream.of(
                Arguments.of(null, 8, 2, invalidWeight),
                Arguments.of(-0.5, 8, 2, invalidWeight),
                Arguments.of(2000.5, 8, 2, invalidWeight),
                Arguments.of(Double.NaN, 8, 2, invalidWeight),
                Arguments.of(Double.POSITIVE_INFINITY, 8, 2, invalidWeight),
                Arguments.of(Double.NEGATIVE_INFINITY, 8, 2, invalidWeight),
                Arguments.of(23.5, null, 2, invalidReps),
                Arguments.of(23.5, 0, 2, invalidReps),
                Arguments.of(23.5, -1, 2, invalidReps),
                Arguments.of(23.5, 10001, 2, invalidReps),
                Arguments.of(23.5, 8, null, "Set number is required"),
                Arguments.of(23.5, 8, 0, invalidSetNumber),
                Arguments.of(23.5, 8, -1, invalidSetNumber),
                Arguments.of(23.5, 8, 1001, invalidSetNumber)
        );
    }

    @Test
    void updateExerciseSet_nullRequest_rejectsWithoutSaving() {
        stubParentFirstLock(50L, originalWorkoutLog, existingSet);

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> exerciseSetService.updateExerciseSet(50L, null));

        assertEquals("Request body cannot be null", exception.getMessage());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void updateExerciseSet_nonexistentSet_returnsNotFoundWithoutSaving() {
        when(exerciseSetRepository.findOwnedWorkoutLogId(404L, OWNER.id())).thenReturn(Optional.empty());

        ResourceNotFoundException exception = assertThrows(ResourceNotFoundException.class,
                () -> exerciseSetService.updateExerciseSet(404L, new ExerciseSetUpdateRequest(2, 23.5, 8)));
        assertEquals("Exercise set not found", exception.getMessage());
        verify(workoutLogRepository, never()).findOwnedForUpdate(any(), any());
        verify(exerciseSetRepository, never()).findOwnedForUpdate(any(), any());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void updateExerciseSet_childDeletedWhileWaitingForParentLock_returnsNotFoundWithoutSaving() {
        when(exerciseSetRepository.findOwnedWorkoutLogId(50L, OWNER.id())).thenReturn(Optional.of(10L));
        when(workoutLogRepository.findOwnedForUpdate(10L, OWNER.id())).thenReturn(Optional.of(originalWorkoutLog));
        when(exerciseSetRepository.findOwnedForUpdate(50L, OWNER.id())).thenReturn(Optional.empty());

        ResourceNotFoundException exception = assertThrows(ResourceNotFoundException.class,
                () -> exerciseSetService.updateExerciseSet(50L, new ExerciseSetUpdateRequest(2, 23.5, 8)));

        assertEquals("Exercise set not found", exception.getMessage());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void createExerciseSet_omittedSetNumber_assignsNextSequentialSetNumber() {
        when(workoutLogRepository.findOwnedForUpdate(10L, OWNER.id())).thenReturn(Optional.of(originalWorkoutLog));
        when(exerciseSetRepository.findMaxSetNumberByWorkoutLogId(10L)).thenReturn(2);
        when(exerciseSetRepository.saveAndFlush(any(ExerciseSet.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ExerciseSet created = exerciseSetService.createExerciseSet(
                new ExerciseSetCreateRequest(10L, null, null, 23.5, 12));

        assertEquals(3, created.getSetNumber());
        assertEquals(23.5, created.getWeight());
        assertEquals(12, created.getReps());
        assertSame(originalWorkoutLog, created.getWorkoutLog());
    }

    @Test
    void createAndUpdateExerciseSet_duplicateSetNumber_throwsConflictWithoutSaving() {
        when(workoutLogRepository.findOwnedForUpdate(10L, OWNER.id())).thenReturn(Optional.of(originalWorkoutLog));
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumber(10L, 1)).thenReturn(true);

        assertThrows(ConflictException.class, () -> exerciseSetService.createExerciseSet(
                new ExerciseSetCreateRequest(10L, null, 1, 23.5, 8)));

        stubParentFirstLock(50L, originalWorkoutLog, existingSet);
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(10L, 2, 50L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> exerciseSetService.updateExerciseSet(
                50L, new ExerciseSetUpdateRequest(2, 23.5, 8)));

        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void createAndUpdateExerciseSet_dataIntegrityViolation_throwsSanitizedConflict() {
        String rawSqlMessage = "Duplicate entry '10-2' for key 'exercise_sets.uq_exercise_sets_workout_set_number'";
        when(workoutLogRepository.findOwnedForUpdate(10L, OWNER.id())).thenReturn(Optional.of(originalWorkoutLog));
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumber(10L, 2)).thenReturn(false);
        when(exerciseSetRepository.saveAndFlush(any(ExerciseSet.class)))
                .thenThrow(new DataIntegrityViolationException(rawSqlMessage));

        ConflictException createConflict = assertThrows(ConflictException.class, () -> exerciseSetService.createExerciseSet(
                new ExerciseSetCreateRequest(10L, null, 2, 23.5, 8)));
        assertEquals("Exercise set conflicts with an existing record", createConflict.getMessage());
        assertFalse(createConflict.getMessage().contains("Duplicate entry"));
        assertFalse(createConflict.getMessage().contains("uq_exercise_sets"));

        stubParentFirstLock(50L, originalWorkoutLog, existingSet);
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(10L, 2, 50L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException(rawSqlMessage))
                .when(exerciseSetRepository).saveAndFlush(existingSet);

        ConflictException updateConflict = assertThrows(ConflictException.class, () -> exerciseSetService.updateExerciseSet(
                50L, new ExerciseSetUpdateRequest(2, 23.5, 8)));
        assertEquals("Exercise set conflicts with an existing record", updateConflict.getMessage());
        assertFalse(updateConflict.getMessage().contains("Duplicate entry"));
        assertFalse(updateConflict.getMessage().contains("uq_exercise_sets"));
    }

    @Test
    void deleteExerciseSet_acquiresParentLockBeforeChildAndNeverModifiesParentWorkoutLog() {
        stubParentFirstLock(50L, originalWorkoutLog, existingSet);

        exerciseSetService.deleteExerciseSet(50L);

        InOrder order = inOrder(exerciseSetRepository, workoutLogRepository);
        order.verify(exerciseSetRepository).findOwnedWorkoutLogId(50L, OWNER.id());
        order.verify(workoutLogRepository).findOwnedForUpdate(10L, OWNER.id());
        order.verify(exerciseSetRepository).findOwnedForUpdate(50L, OWNER.id());
        order.verify(exerciseSetRepository).delete(existingSet);
        order.verify(exerciseSetRepository).flush();
        verify(workoutLogRepository, never()).save(any());
        verify(workoutLogRepository, never()).delete(any());
    }

    @ParameterizedTest
    @MethodSource("invalidAuthentications")
    void directOperationsRejectInvalidAuthenticationBeforeAccessingAnyRepository(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);

        assertThrows(AuthenticationCredentialsNotFoundException.class, exerciseSetService::getAllExerciseSets);
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> exerciseSetService.getExerciseSetById(50L));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> exerciseSetService.createExerciseSet(new ExerciseSetCreateRequest(10L, null, 2, 23.5, 8)));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> exerciseSetService.updateExerciseSet(50L, new ExerciseSetUpdateRequest(2, 23.5, 8)));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> exerciseSetService.deleteExerciseSet(50L));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> exerciseSetService.getProgressByExerciseId(1L));
        verifyNoInteractions(exerciseSetRepository, workoutLogRepository);
    }

    static Stream<Arguments> invalidAuthentications() {
        return Stream.of(
                Arguments.of((Authentication) null),
                Arguments.of(UsernamePasswordAuthenticationToken.unauthenticated(OWNER, null)),
                Arguments.of(authenticated("unexpected")),
                Arguments.of(authenticated(new SessionUser(null, "invalid", "invalid@example.test"))),
                Arguments.of(authenticated(new SessionUser(0L, "invalid", "invalid@example.test"))));
    }

    private void stubParentFirstLock(Long setId, WorkoutLog workout, ExerciseSet set) {
        when(exerciseSetRepository.findOwnedWorkoutLogId(setId, OWNER.id())).thenReturn(Optional.of(workout.getId()));
        when(workoutLogRepository.findOwnedForUpdate(workout.getId(), OWNER.id())).thenReturn(Optional.of(workout));
        when(exerciseSetRepository.findOwnedForUpdate(setId, OWNER.id())).thenReturn(Optional.of(set));
    }

    private static Authentication authenticated(Object principal) {
        return UsernamePasswordAuthenticationToken.authenticated(principal, null,
                AuthorityUtils.createAuthorityList("ROLE_USER"));
    }
}
