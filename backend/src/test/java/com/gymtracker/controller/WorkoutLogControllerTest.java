package com.gymtracker.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real filters/controller/service with synthetic records and mocked persistence; no MySQL access. */
@WebMvcTest(WorkoutLogController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, WorkoutLogService.class})
class WorkoutLogControllerTest {

    private static final SessionUser A = new SessionUser(41L, "alice", "alice@example.com");
    private static final SessionUser B = new SessionUser(82L, "bob", "bob@example.com");
    private static final LocalDate DATE = LocalDate.of(2026, 11, 16);
    private static final String BASE = "/api/workout-logs";
    private static final String CREATE = "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":8}";
    private static final String UPDATE = "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\"}";
    private static final String NOT_FOUND = "{\"status\":404,\"message\":\"Workout log not found\",\"error\":\"Workout log not found\"}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;
    @MockitoBean private WorkoutLogRepository workouts;
    @MockitoBean private ExerciseSetRepository sets;
    @MockitoBean private UserRepository users;
    @MockitoBean private ExerciseRepository exercises;
    private final Map<Long, WorkoutLog> records = new HashMap<>();
    private final Map<Long, ExerciseSet> setRecords = new HashMap<>();
    private User alice;
    private User bob;
    private Exercise squat;

    @BeforeEach
    void setUp() {
        alice = new User(A.id(), A.username(), A.email(), "synthetic-hash-a");
        bob = new User(B.id(), B.username(), B.email(), "synthetic-hash-b");
        squat = new Exercise(2L, "Squat", "Legs");
        Exercise bench = new Exercise(3L, "Bench", "Chest");
        records.clear();
        setRecords.clear();
        records.put(10L, new WorkoutLog(10L, alice, squat, DATE));
        records.put(11L, new WorkoutLog(11L, alice, squat, DATE.minusDays(1)));
        records.put(12L, new WorkoutLog(12L, alice, squat, null));
        records.put(13L, new WorkoutLog(13L, alice, squat, DATE)); // Dependency-free workout.
        records.put(20L, new WorkoutLog(20L, bob, squat, DATE));
        records.put(30L, new WorkoutLog(30L, null, squat, DATE));
        setRecords.put(101L, new ExerciseSet(101L, records.get(10L), 1, 59.5, 8));
        setRecords.put(102L, new ExerciseSet(102L, records.get(11L), 2, 55.5, 9));
        setRecords.put(103L, new ExerciseSet(103L, records.get(12L), 1, 50.0, 10));
        setRecords.put(201L, new ExerciseSet(201L, records.get(20L), 1, 90.0, 5));
        setRecords.put(301L, new ExerciseSet(301L, records.get(30L), 1, 70.0, 7));
        setRecords.put(401L, new ExerciseSet(401L, null, 1, 20.0, 5));

        when(workouts.findOwnedFiltered(anyLong(), isNull(), isNull(), any())).thenAnswer(invocation -> {
            Long ownerId = invocation.getArgument(0);
            return records.values().stream().filter(log -> ownedBy(log, ownerId))
                    .sorted(Comparator
                            .comparing(WorkoutLog::getWorkoutDate, Comparator.nullsLast(Comparator.reverseOrder()))
                            .thenComparing(WorkoutLog::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        });
        when(workouts.findByIdAndUser_Id(anyLong(), anyLong())).thenAnswer(invocation -> ownedRecord(
                invocation.getArgument(0), invocation.getArgument(1)));
        when(workouts.findOwnedForUpdate(anyLong(), anyLong())).thenAnswer(invocation -> ownedRecord(
                invocation.getArgument(0), invocation.getArgument(1)));
        when(sets.findByWorkoutLog_IdInOrderBySetNumberAscIdAsc(any())).thenAnswer(invocation -> {
            java.util.Collection<Long> ids = invocation.getArgument(0);
            return setRecords.values().stream()
                    .filter(set -> set.getWorkoutLog() != null && ids.contains(set.getWorkoutLog().getId()))
                    .sorted(Comparator
                            .comparing(ExerciseSet::getSetNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(ExerciseSet::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
        });
        when(sets.existsByWorkoutLog_Id(anyLong())).thenAnswer(invocation -> setRecords.values().stream()
                .anyMatch(set -> set.getWorkoutLog() != null
                        && set.getWorkoutLog().getId().equals(invocation.<Long>getArgument(0))));
        when(users.findById(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return Optional.ofNullable(A.id().equals(id) ? alice : B.id().equals(id) ? bob : null);
        });
        when(exercises.findById(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return Optional.ofNullable(id.equals(2L) ? squat : id.equals(3L) ? bench : null);
        });
        when(workouts.save(any(WorkoutLog.class))).thenAnswer(invocation -> {
            WorkoutLog log = invocation.getArgument(0);
            if (log.getId() == null) log.setId(100L);
            records.put(log.getId(), log);
            return log;
        });
        when(sets.save(any(ExerciseSet.class))).thenAnswer(invocation -> {
            ExerciseSet set = invocation.getArgument(0);
            if (set.getId() == null) set.setId(500L);
            setRecords.put(set.getId(), set);
            return set;
        });
        doAnswer(invocation -> {
            records.remove(invocation.<WorkoutLog>getArgument(0).getId());
            return null;
        }).when(workouts).delete(any(WorkoutLog.class));
    }

    @Test
    void listContainsOnlyEachUsersWorkoutsAndNewAccountSeesEmptyArray() throws Exception {
        mvc.perform(get(BASE).with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].user").doesNotExist());
        mvc.perform(get(BASE).with(sessionUser(B))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(20));
        mvc.perform(get(BASE).with(sessionUser(new SessionUser(99L, "new", "new@example.com"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void historyContainsAllOwnedWorkoutsIncludingZeroSetWorkoutsSortedNewestFirst() throws Exception {
        // Add a 2nd set to workout 10 to verify multi-set grouping and setNumber ordering.
        setRecords.put(104L, new ExerciseSet(104L, records.get(10L), 2, 62.5, 6));

        mvc.perform(get(BASE + "/history").with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].id").value(13))
                .andExpect(jsonPath("$[0].workoutDate").value("2026-11-16"))
                .andExpect(jsonPath("$[0].sets.length()").value(0))
                .andExpect(jsonPath("$[0].exerciseSetId").isEmpty())
                .andExpect(jsonPath("$[1].id").value(10))
                .andExpect(jsonPath("$[1].exerciseSetId").value(101))
                .andExpect(jsonPath("$[1].exerciseName").value("Squat"))
                .andExpect(jsonPath("$[1].workoutDate").value("2026-11-16"))
                .andExpect(jsonPath("$[1].weight").value(59.5)).andExpect(jsonPath("$[1].reps").value(8))
                .andExpect(jsonPath("$[1].setNumber").value(1))
                .andExpect(jsonPath("$[1].sets.length()").value(2))
                .andExpect(jsonPath("$[1].sets[0].id").value(101))
                .andExpect(jsonPath("$[1].sets[1].id").value(104))
                .andExpect(jsonPath("$[1].sets[1].weight").value(62.5))
                .andExpect(jsonPath("$[1].user").doesNotExist())
                .andExpect(jsonPath("$[1].workoutLog").doesNotExist())
                .andExpect(jsonPath("$[1].exerciseSet").doesNotExist())
                .andExpect(jsonPath("$[2].id").value(11))
                .andExpect(jsonPath("$[2].exerciseSetId").value(102))
                .andExpect(jsonPath("$[3].id").value(12))
                .andExpect(jsonPath("$[3].exerciseSetId").value(103))
                .andExpect(jsonPath("$[3].workoutDate").isEmpty());
        mvc.perform(get(BASE + "/history").with(sessionUser(B))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].exerciseSetId").value(201));
        mvc.perform(get(BASE + "/history").with(sessionUser(new SessionUser(99L, "new", "new@example.com"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        verify(sets, never()).findAll();
        verify(workouts, never()).findAll();
    }

    @Test
    void ownerCanGetWorkout() throws Exception {
        mvc.perform(get(BASE + "/10").with(sessionUser(A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10)).andExpect(jsonPath("$.user").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({"GET, 20", "PUT, 20", "DELETE, 20", "GET, 30", "PUT, 30", "DELETE, 30",
            "GET, 999", "PUT, 999", "DELETE, 999"})
    void foreignOwnerlessAndMissingWorkoutsReturnIdentical404(String method, Long id) throws Exception {
        String before = snapshot();
        mvc.perform(request(HttpMethod.valueOf(method), BASE + "/" + id).with(sessionUser(A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isNotFound()).andExpect(content().json(NOT_FOUND, true));
        assertEquals(before, snapshot());
        verify(workouts, never()).save(any());
        verify(workouts, never()).delete(any());
        verifyNoInteractions(sets);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"userId\":82", ",\"user\":{\"id\":82}",
            ",\"id\":20,\"userId\":82,\"user\":{\"id\":82}"})
    void creationUsesNewIdsAndSessionOwnerAndPreservesInitialSet(String extra) throws Exception {
        String foreignBefore = mapper.writeValueAsString(records.get(20L));
        String json = CREATE.substring(0, CREATE.length() - 1) + extra + "}";
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.exerciseSetId").value(500)).andExpect(jsonPath("$.user").doesNotExist())
                .andExpect(jsonPath("$.exerciseName").value("Squat")).andExpect(jsonPath("$.weight").value(59.5))
                .andExpect(jsonPath("$.reps").value(8)).andExpect(jsonPath("$.setNumber").value(1));
        assertSame(alice, records.get(100L).getUser());
        assertSame(records.get(100L), setRecords.get(500L).getWorkoutLog());
        assertEquals(foreignBefore, mapper.writeValueAsString(records.get(20L)));
        verify(users, never()).findById(B.id());
    }

    @Test
    void secondUserCanCreateUsingNestedExerciseIdWithoutChangingCatalog() throws Exception {
        String json = CREATE.replace("\"exerciseId\":2", "\"exercise\":{\"id\":2,\"name\":\"spoofed\"}")
                .replace("59.5", "0");
        mvc.perform(post(BASE).with(sessionUser(B)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.user").doesNotExist())
                .andExpect(jsonPath("$.exerciseName").value("Squat")).andExpect(jsonPath("$.weight").value(0.0));
        assertSame(bob, records.get(100L).getUser());
        assertEquals("Squat", squat.getName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"userId\":82", "\"user\":{\"id\":82}", "\"userId\":41", "\"user\":null",
            "\"userId\":82,\"ownershipSupplied\":false"})
    void updateRejectsOwnershipFieldsEvenIfAttemptedFlagOverride(String ownerFields) throws Exception {
        String before = snapshot();
        String json = UPDATE.substring(0, UPDATE.length() - 1) + "," + ownerFields + "}";
        mvc.perform(put(BASE + "/13").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Workout ownership cannot be changed"));
        assertEquals(before, snapshot());
    }

    @Test
    void dependencyFreeUpdateChangesOnlyCatalogReferenceAndDateIgnoringPostedRecordId() throws Exception {
        mvc.perform(put(BASE + "/13").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":20,\"exercise\":{\"id\":3,\"name\":\"spoof\"},\"workoutDate\":\"2026-11-17\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(13))
                .andExpect(jsonPath("$.user").doesNotExist()).andExpect(jsonPath("$.exercise.name").value("Bench"))
                .andExpect(jsonPath("$.workoutDate").value("2026-11-17"));
        assertSame(alice, records.get(13L).getUser());
        assertSame(bob, records.get(20L).getUser());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"exerciseId\":3,\"workoutDate\":\"2026-11-16\"}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-17\"}"})
    void updateWithSetsCannotRelabelExerciseOrDate(String json) throws Exception {
        String before = snapshot();
        mvc.perform(put(BASE + "/10").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        assertEquals(before, snapshot());
    }

    @Test
    void unchangedParentUpdateWithSetsIsAllowed() throws Exception {
        mvc.perform(put(BASE + "/10").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(10));
        assertSame(records.get(10L), setRecords.get(101L).getWorkoutLog());
    }

    @Test
    void deleteWithSetsIs409AndNeverSilentlyDeletesSets() throws Exception {
        String before = snapshot();
        mvc.perform(delete(BASE + "/10").with(sessionUser(A)).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        assertEquals(before, snapshot());
        verify(workouts, never()).delete(any());
        verify(sets, never()).delete(any());
        verify(sets, never()).deleteById(any());
    }

    @Test
    void deleteDependencyFreeWorkoutPreservesAllSetsAndForeignWorkouts() throws Exception {
        String beforeSets = mapper.writeValueAsString(setRecords);
        mvc.perform(delete(BASE + "/13").with(sessionUser(A)).with(csrf())).andExpect(status().isNoContent());
        assertFalse(records.containsKey(13L));
        assertTrue(records.containsKey(20L));
        assertEquals(beforeSets, mapper.writeValueAsString(setRecords));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "{", "[]",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"reps\":8}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":1e309,\"reps\":8}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":\"NaN\",\"reps\":8}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":-1,\"reps\":8}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":0}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":-3}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":2.5}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":2.0}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":2147483648}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":\"8\"}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":59.5,\"reps\":\"bad\"}"})
    void invalidCreationReturns400WithoutWrites(String json) throws Exception {
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        verify(workouts, never()).save(any());
        verify(sets, never()).save(any());
    }

    @Test
    void creationAcceptsDecimalWeightWithExactIntegerReps() throws Exception {
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exerciseId\":2,\"workoutDate\":\"2026-11-16\",\"weight\":23.5,\"reps\":12}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.weight").value(23.5))
                .andExpect(jsonPath("$.reps").value(12));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "{\"exerciseId\":0,\"workoutDate\":\"2026-11-16\"}",
            "{\"exerciseId\":2}", "{\"workoutDate\":\"2026-11-16\"}",
            "{\"exerciseId\":2,\"workoutDate\":\"2026-02-30\"}",
            "{\"exerciseId\":2,\"workoutDate\":\"invalid\"}"})
    void invalidParentFieldsReturn400OnPostAndPut(String json) throws Exception {
        String before = snapshot();
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        mvc.perform(put(BASE + "/13").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        assertEquals(before, snapshot());
    }

    @Test
    void unknownCatalogExerciseRetainsUseful404OnCreateAndDependencyFreeUpdate() throws Exception {
        mvc.perform(post(BASE).with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE.replace("\"exerciseId\":2", "\"exerciseId\":999")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Exercise not found with id: 999"));
        mvc.perform(put(BASE + "/13").with(sessionUser(A)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE.replace("\"exerciseId\":2", "\"exerciseId\":999")))
                .andExpect(status().isNotFound());
        verify(workouts, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"GET, ''", "GET, /10", "GET, /history", "POST, ''", "PUT, /10", "DELETE, /10"})
    void anonymousRequestsAre401WithValidCsrf(String method, String suffix) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), BASE + suffix).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(workouts, sets, users, exercises);
    }

    @ParameterizedTest
    @CsvSource({"POST, ''", "PUT, /10", "DELETE, /10"})
    void missingAndInvalidCsrfAre403WithOrWithoutAuthentication(String method, String suffix) throws Exception {
        for (boolean authenticated : List.of(false, true)) {
            for (boolean invalidToken : List.of(false, true)) {
                var request = request(HttpMethod.valueOf(method), BASE + suffix)
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE);
                if (authenticated) request.with(sessionUser(A));
                if (invalidToken) request.with(csrf().useInvalidToken());
                mvc.perform(request).andExpect(status().isForbidden());
            }
        }
        verifyNoInteractions(workouts, sets, users, exercises);
    }

    private boolean ownedBy(WorkoutLog log, Long userId) {
        return log.getUser() != null && userId.equals(log.getUser().getId());
    }

    private Optional<WorkoutLog> ownedRecord(Long id, Long userId) {
        return Optional.ofNullable(records.get(id)).filter(log -> ownedBy(log, userId));
    }

    private String snapshot() throws Exception {
        return mapper.writeValueAsString(records) + mapper.writeValueAsString(setRecords);
    }
}
