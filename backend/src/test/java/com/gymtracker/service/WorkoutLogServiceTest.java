package com.gymtracker.service;

import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.dto.WorkoutLogUpdateRequest;
import com.gymtracker.dto.WorkoutResponse;
import com.gymtracker.dto.WorkoutRequest;
import com.gymtracker.dto.WorkoutSubmissionRequest;
import com.gymtracker.exception.BadRequestException;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.exception.ResourceNotFoundException;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.SessionUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkoutLogServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 16);
    @Mock private WorkoutLogRepository workouts;
    @Mock private UserRepository users;
    @Mock private ExerciseRepository exercises;
    @Mock private ExerciseSetRepository sets;
    @InjectMocks private WorkoutLogService service;
    private User owner;
    private Exercise exercise;

    @BeforeEach
    void setUp() {
        owner = new User(41L, "alice", "alice@example.com", "synthetic");
        exercise = new Exercise(2L, "Squat", "Legs");
        authenticate(new SessionUser(owner.getId(), owner.getUsername(), owner.getEmail()));
    }

    @AfterEach
    void clearContext() { SecurityContextHolder.clearContext(); }

    @Test
    void listAndGetUseSessionOwnerAndNeverGlobalQueries() {
        WorkoutLog log = record(10L);
        when(workouts.findOwnedFiltered(eq(41L), isNull(), isNull(), any())).thenReturn(List.of(log));
        when(workouts.findByIdAndUser_Id(10L, 41L)).thenReturn(Optional.of(log));
        assertEquals(List.of(log), service.getAllWorkoutLogs());
        assertSame(log, service.getWorkoutLogById(10L));
        verify(workouts, never()).findAll();
        verify(workouts, never()).findById(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void initialSetAndWorkoutShareOneTransactionThatRollsBackIfSetSaveFails(boolean failSetSave) {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        SimpleTransactionStatus transaction = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(transaction);
        ProxyFactory factory = new ProxyFactory(service);
        factory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        WorkoutLogService transactional = (WorkoutLogService) factory.getProxy();
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(exercises.findById(2L)).thenReturn(Optional.of(exercise));
        when(workouts.save(any(WorkoutLog.class))).thenAnswer(invocation -> {
            WorkoutLog log = invocation.getArgument(0);
            assertNull(log.getId());
            assertSame(owner, log.getUser());
            log.setId(100L);
            return log;
        });
        when(sets.save(any(ExerciseSet.class))).thenAnswer(invocation -> {
            ExerciseSet set = invocation.getArgument(0);
            assertNull(set.getId());
            assertEquals(100L, set.getWorkoutLog().getId());
            assertSame(owner, set.getWorkoutLog().getUser());
            assertEquals(1, set.getSetNumber());
            assertEquals(59.5, set.getWeight());
            assertEquals(8, set.getReps());
            if (failSetSave) throw new DataIntegrityViolationException("synthetic set failure");
            set.setId(200L);
            return set;
        });

        if (failSetSave) {
            assertThrows(DataIntegrityViolationException.class, () -> transactional.submitWorkout(validRequest()));
            verify(manager).rollback(transaction);
            verify(manager, never()).commit(any());
        } else {
            WorkoutResponse response = transactional.submitWorkout(validRequest());
            assertEquals(100L, response.getId());
            assertEquals(200L, response.getExerciseSetId());
            assertEquals("Squat", response.getExerciseName());
            assertEquals(DATE, response.getWorkoutDate());
            verify(manager).commit(transaction);
            verify(manager, never()).rollback(any());
        }
        verify(manager).getTransaction(argThat(definition -> !definition.isReadOnly()
                && definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRED));
        var order = inOrder(workouts, sets);
        order.verify(workouts).save(any(WorkoutLog.class));
        order.verify(sets).save(any(ExerciseSet.class));
    }

    @Test
    void historyQueriesOwnedWorkoutsIncludingEmptyAndSortsNewestFirstWithNullDatesLast() {
        WorkoutLog dated = record(10L);
        WorkoutLog emptyToday = new WorkoutLog(13L, owner, exercise, DATE);
        WorkoutLog older = new WorkoutLog(11L, owner, exercise, DATE.minusDays(1));
        WorkoutLog undated = new WorkoutLog(12L, owner, exercise, null);
        when(workouts.findOwnedFiltered(eq(41L), isNull(), isNull(), any()))
                .thenReturn(List.of(emptyToday, dated, older, undated));
        when(sets.findByWorkoutLog_IdInOrderBySetNumberAscIdAsc(List.of(13L, 10L, 11L, 12L))).thenReturn(List.of(
                new ExerciseSet(201L, dated, 1, 59.5, 8),
                new ExerciseSet(204L, dated, 2, 62.5, 6),
                new ExerciseSet(202L, older, 1, 55.0, 6),
                new ExerciseSet(203L, undated, 1, 50.0, 5)));

        List<WorkoutResponse> history = service.getWorkoutHistory();
        assertEquals(List.of(13L, 10L, 11L, 12L), history.stream().map(WorkoutResponse::getId).toList());
        assertTrue(history.get(0).getSets().isEmpty());
        assertNull(history.get(0).getExerciseSetId());
        assertEquals(List.of(201L, 204L),
                history.get(1).getSets().stream().map(com.gymtracker.dto.ExerciseSetResponse::id).toList());
        assertEquals(59.5, history.get(1).getWeight());
        assertNull(history.get(3).getWorkoutDate());
        verify(workouts, never()).findAll();
        verify(sets, never()).findAll();
    }

    @ParameterizedTest
    @ValueSource(longs = {20L, 30L, 999L})
    void missingForeignAndOwnerlessWorkoutsHaveSameErrorBeforeAnyMutation(Long id) {
        when(workouts.findByIdAndUser_Id(id, 41L)).thenReturn(Optional.empty());
        when(workouts.findOwnedForUpdate(id, 41L)).thenReturn(Optional.empty());
        assertEquals("Workout log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.getWorkoutLogById(id)).getMessage());
        assertEquals("Workout log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.updateWorkoutLog(id, new WorkoutLogUpdateRequest(2L, DATE))).getMessage());
        assertEquals("Workout log not found", assertThrows(ResourceNotFoundException.class,
                () -> service.deleteWorkoutLog(id)).getMessage());
        verify(workouts, never()).save(any());
        verify(workouts, never()).delete(any());
        verifyNoInteractions(sets, exercises, users);
    }

    @ParameterizedTest
    @MethodSource("invalidCreateRequests")
    void invalidCreateCannotWriteAnything(WorkoutLogRequest request) {
        assertThrows(BadRequestException.class, () -> service.submitWorkout(request));
        verifyNoInteractions(workouts, sets, users, exercises);
    }

    static Stream<WorkoutLogRequest> invalidCreateRequests() {
        return Stream.of(null, new WorkoutLogRequest(null, DATE, 59.5, 8), new WorkoutLogRequest(0L, DATE, 59.5, 8),
                new WorkoutLogRequest(-1L, DATE, 59.5, 8), new WorkoutLogRequest(2L, null, 59.5, 8),
                new WorkoutLogRequest(2L, DATE, null, 8), new WorkoutLogRequest(2L, DATE, -0.1, 8),
                new WorkoutLogRequest(2L, DATE, Double.NaN, 8),
                new WorkoutLogRequest(2L, DATE, Double.POSITIVE_INFINITY, 8),
                new WorkoutLogRequest(2L, DATE, Double.NEGATIVE_INFINITY, 8),
                new WorkoutLogRequest(2L, DATE, 59.5, null), new WorkoutLogRequest(2L, DATE, 59.5, 0),
                new WorkoutLogRequest(2L, DATE, 59.5, -1));
    }

    @Test
    void missingExerciseOrStaleSessionCannotWriteWorkoutOrSet() {
        when(users.findById(41L)).thenReturn(Optional.empty());
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.submitWorkout(validRequest()));
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(exercises.findById(2L)).thenReturn(Optional.empty());
        assertEquals("Exercise not found with id: 2", assertThrows(ResourceNotFoundException.class,
                () -> service.submitWorkout(validRequest())).getMessage());
        verifyNoInteractions(workouts, sets);
    }

    @Test
    void legacyRequestAliasesDiscardOwnerArguments() {
        when(users.findById(41L)).thenReturn(Optional.of(owner));
        when(exercises.findById(2L)).thenReturn(Optional.of(exercise));
        List<WorkoutLog> savedWorkouts = new java.util.ArrayList<>();
        when(workouts.save(any(WorkoutLog.class))).thenAnswer(invocation -> {
            WorkoutLog w = invocation.getArgument(0);
            savedWorkouts.add(w);
            return w;
        });
        when(sets.save(any(ExerciseSet.class))).thenAnswer(invocation -> invocation.getArgument(0));
        for (WorkoutLogRequest request : List.of(new WorkoutLogRequest(82L, 2L, DATE, 59.5, 8),
                new WorkoutRequest(82L, 2L, DATE, 59.5, 8),
                new WorkoutSubmissionRequest(82L, 2L, DATE, 59.5, 8))) {
            assertNotNull(service.submitWorkout(request));
        }
        assertEquals(3, savedWorkouts.size());
        savedWorkouts.forEach(w -> assertSame(owner, w.getUser()));
        verify(users, never()).findById(82L);
    }

    @Test
    void updateWithoutSetsPreservesIdAndOwnerAndUsesManagedCatalogExercise() {
        WorkoutLog existing = record(10L);
        Exercise changed = new Exercise(3L, "Bench", "Chest");
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(existing));
        when(exercises.findById(3L)).thenReturn(Optional.of(changed));
        when(workouts.save(existing)).thenReturn(existing);
        WorkoutLog result = service.updateWorkoutLog(10L, new WorkoutLogUpdateRequest(3L, DATE.plusDays(1)));
        assertSame(owner, result.getUser());
        assertEquals(10L, result.getId());
        assertSame(changed, result.getExercise());
        assertEquals(DATE.plusDays(1), result.getWorkoutDate());
        verify(sets).existsByWorkoutLog_Id(10L);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changingExerciseOrDateWithSetsIs409AndDoesNotRelabelHistory(boolean changeExercise) {
        WorkoutLog existing = record(10L);
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(existing));
        when(sets.existsByWorkoutLog_Id(10L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.updateWorkoutLog(10L,
                new WorkoutLogUpdateRequest(changeExercise ? 3L : 2L, changeExercise ? DATE : DATE.plusDays(1))));
        assertSame(owner, existing.getUser());
        assertSame(exercise, existing.getExercise());
        assertEquals(DATE, existing.getWorkoutDate());
        verify(workouts, never()).save(any());
    }

    @Test
    void invalidUpdateCannotPartiallyMutateOrTransferOwnership() {
        WorkoutLog existing = record(10L);
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(existing));
        WorkoutLogUpdateRequest ownership = new WorkoutLogUpdateRequest(3L, DATE.plusDays(1));
        ownership.setUserId(null);
        for (WorkoutLogUpdateRequest request : new WorkoutLogUpdateRequest[] {
                null, ownership, new WorkoutLogUpdateRequest(null, DATE), new WorkoutLogUpdateRequest(0L, DATE),
                new WorkoutLogUpdateRequest(2L, null)}) {
            assertThrows(BadRequestException.class, () -> service.updateWorkoutLog(10L, request));
        }
        assertSame(owner, existing.getUser());
        assertSame(exercise, existing.getExercise());
        assertEquals(DATE, existing.getWorkoutDate());
        verify(workouts, never()).save(any());
        verifyNoInteractions(sets, exercises);
    }

    @Test
    void deletionWithSetsIs409WithoutTouchingSetsOrDeletingWorkout() {
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(record(10L)));
        when(sets.existsByWorkoutLog_Id(10L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.deleteWorkoutLog(10L));
        verify(workouts, never()).delete(any());
        verify(sets, never()).delete(any());
        verify(sets, never()).deleteById(any());
    }

    @Test
    void dependencyFreeDeletionUsesOwnedEntityAndFlushesConstraintChecks() {
        WorkoutLog existing = record(10L);
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(existing));
        service.deleteWorkoutLog(10L);
        var order = inOrder(workouts);
        order.verify(workouts).delete(existing);
        order.verify(workouts).flush();
        verify(workouts, never()).deleteById(any());
        verify(sets, never()).delete(any());
    }

    @Test
    void databaseForeignKeyFailureIsTranslatedToControlled409() {
        when(workouts.findOwnedForUpdate(10L, 41L)).thenReturn(Optional.of(record(10L)));
        doThrow(new DataIntegrityViolationException("synthetic SQL details")).when(workouts).flush();
        assertEquals("Workout cannot be deleted while dependent records exist",
                assertThrows(ConflictException.class, () -> service.deleteWorkoutLog(10L)).getMessage());
    }

    @Test
    void everyServiceEntryPointRequiresAuthenticatedSessionUser() {
        SecurityContextHolder.clearContext();
        assertMethodsRejectIdentity();
        authenticate("unexpected");
        assertMethodsRejectIdentity();
        authenticate(new SessionUser(null, "missing-id", "missing@example.com"));
        assertMethodsRejectIdentity();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated(
                new SessionUser(41L, "alice", "alice@example.com"), null));
        assertMethodsRejectIdentity();
        verifyNoInteractions(workouts, sets, users, exercises);
    }

    private void assertMethodsRejectIdentity() {
        assertThrows(AuthenticationCredentialsNotFoundException.class, service::getAllWorkoutLogs);
        assertThrows(AuthenticationCredentialsNotFoundException.class, service::getWorkoutHistory);
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.getWorkoutLogById(10L));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.submitWorkout(validRequest()));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> service.updateWorkoutLog(10L, new WorkoutLogUpdateRequest(2L, DATE)));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.deleteWorkoutLog(10L));
    }

    private WorkoutLog record(Long id) { return new WorkoutLog(id, owner, exercise, DATE); }
    private WorkoutLogRequest validRequest() { return new WorkoutLogRequest(2L, DATE, 59.5, 8); }
    private void authenticate(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
    }
}
