package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.ExerciseSetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExerciseSetController.class)
@Import({ExerciseSetService.class, GlobalExceptionHandler.class, SecurityConfig.class})
class ExerciseSetControllerTest {

    private static final String PATH = "/api/exercise-sets";
    private static final SessionUser USER_A = new SessionUser(11L, "alice", "alice@example.test");
    private static final SessionUser USER_B = new SessionUser(22L, "bob", "bob@example.test");
    private static final String FIELDS = "\"weight\":23.5,\"reps\":8,\"setNumber\":2";
    private static final String SET_NOT_FOUND = """
            {"status":404,"message":"Exercise set not found","error":"Exercise set not found"}
            """;
    private static final String WORKOUT_NOT_FOUND = """
            {"status":404,"message":"Workout log not found","error":"Workout log not found"}
            """;

    @MockitoBean
    private LoginAuthenticationProvider loginAuthenticationProvider;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExerciseSetRepository exerciseSetRepository;

    @MockitoBean
    private WorkoutLogRepository workoutLogRepository;

    private final LocalDate date = LocalDate.of(2026, 10, 17);
    private final WorkoutLog workoutA = new WorkoutLog(10L, entityFor(USER_A), null, date);
    private final WorkoutLog workoutB = new WorkoutLog(20L, entityFor(USER_B), null, date);
    private final WorkoutLog ownerlessWorkout = new WorkoutLog(30L, null, null, date);
    private final ExerciseSet setA = new ExerciseSet(50L, workoutA, 1, 20.0, 10);
    private final ExerciseSet setB = new ExerciseSet(60L, workoutB, 1, 30.0, 12);
    private final List<ExerciseSet> sets = List.of(setA, setB,
            new ExerciseSet(70L, ownerlessWorkout, 1, 35.0, 9),
            new ExerciseSet(80L, null, 1, 40.0, 8));

    @BeforeEach
    void stubOwnedQueries() {
        when(exerciseSetRepository.findByWorkoutLog_User_IdOrderByIdDesc(anyLong(), any()))
                .thenAnswer(call -> sets.stream().filter(set -> owns(set.getWorkoutLog(), call.getArgument(0))).toList());
        when(exerciseSetRepository.findByIdAndWorkoutLog_User_Id(anyLong(), anyLong()))
                .thenAnswer(call -> ownedSet(call.getArgument(0), call.getArgument(1)));
        when(exerciseSetRepository.findOwnedWorkoutLogId(anyLong(), anyLong()))
                .thenAnswer(call -> ownedSet(call.getArgument(0), call.getArgument(1))
                        .map(ExerciseSet::getWorkoutLog)
                        .map(WorkoutLog::getId));
        when(exerciseSetRepository.findOwnedForUpdate(anyLong(), anyLong()))
                .thenAnswer(call -> ownedSet(call.getArgument(0), call.getArgument(1)));
        when(workoutLogRepository.findOwnedForUpdate(anyLong(), anyLong())).thenAnswer(call ->
                List.of(workoutA, workoutB, ownerlessWorkout).stream()
                        .filter(workout -> workout.getId().equals(call.getArgument(0)))
                        .filter(workout -> owns(workout, call.getArgument(1)))
                        .findFirst());
        when(exerciseSetRepository.findMaxSetNumberByWorkoutLogId(anyLong())).thenAnswer(call ->
                sets.stream()
                        .filter(set -> set.getWorkoutLog() != null && call.getArgument(0).equals(set.getWorkoutLog().getId()))
                        .map(ExerciseSet::getSetNumber)
                        .filter(java.util.Objects::nonNull)
                        .max(Integer::compareTo)
                        .orElse(0));
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumber(anyLong(), any(Integer.class))).thenAnswer(call ->
                sets.stream().anyMatch(set -> set.getWorkoutLog() != null
                        && call.getArgument(0).equals(set.getWorkoutLog().getId())
                        && call.getArgument(1).equals(set.getSetNumber())));
        when(exerciseSetRepository.existsByWorkoutLog_IdAndSetNumberAndIdNot(
                anyLong(), any(Integer.class), anyLong())).thenAnswer(call ->
                sets.stream().anyMatch(set -> set.getWorkoutLog() != null
                        && call.getArgument(0).equals(set.getWorkoutLog().getId())
                        && call.getArgument(1).equals(set.getSetNumber())
                        && !call.getArgument(2).equals(set.getId())));
    }

    @Test
    void listReturnsOnlyOwnedSetsAndNewAccountGetsEmptyArray() throws Exception {
        mockMvc.perform(get(PATH).with(sessionUser(USER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(50));
        mockMvc.perform(get(PATH).with(sessionUser(USER_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(60));
        mockMvc.perform(get(PATH).with(sessionUser(new SessionUser(33L, "new", "new@example.test"))))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", true));
        verify(exerciseSetRepository).findByWorkoutLog_User_IdOrderByIdDesc(eq(USER_A.id()), any());
        verify(exerciseSetRepository).findByWorkoutLog_User_IdOrderByIdDesc(eq(USER_B.id()), any());
    }

    @Test
    void ownersCanReadTheirOwnSets() throws Exception {
        mockMvc.perform(get(PATH + "/50").with(sessionUser(USER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workoutLogId").value(10))
                .andExpect(jsonPath("$.workoutLog").doesNotExist());
        mockMvc.perform(get(PATH + "/60").with(sessionUser(USER_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workoutLogId").value(20))
                .andExpect(jsonPath("$.workoutLog").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void foreignMissingOwnerlessAndOrphanedSetsReturnTheSame404(String method) throws Exception {
        for (long id : List.of(60L, 70L, 80L, 404L)) {
            mockMvc.perform(setRequest(method, PATH + "/" + id).with(sessionUser(USER_A)).with(csrf()))
                    .andExpect(status().isNotFound())
                    .andExpect(content().json(SET_NOT_FOUND, true));
        }
        assertEquals(30.0, setB.getWeight());
        assertSame(workoutB, setB.getWorkoutLog());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
        verify(exerciseSetRepository, never()).delete(any(ExerciseSet.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"workoutLogId\":10",
            "\"workoutLog\":{\"id\":10,\"user\":{\"id\":22},\"workoutDate\":\"2000-01-01\"}"
    })
    void createSavesAFreshSetUnderTheOwnedParentDespiteClientIds(String parent) throws Exception {
        when(exerciseSetRepository.saveAndFlush(any(ExerciseSet.class))).thenAnswer(call -> {
            ExerciseSet created = call.getArgument(0);
            assertNull(created.getId());
            assertSame(workoutA, created.getWorkoutLog());
            created.setId(90L);
            return created;
        });

        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" + parent + "," + FIELDS + ",\"id\":60,\"userId\":22,\"user\":{\"id\":22}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(90))
                .andExpect(jsonPath("$.weight").value(23.5))
                .andExpect(jsonPath("$.reps").value(8))
                .andExpect(jsonPath("$.setNumber").value(2))
                .andExpect(jsonPath("$.workoutLogId").value(10))
                .andExpect(jsonPath("$.workoutLog").doesNotExist());

        verify(workoutLogRepository).findOwnedForUpdate(10L, USER_A.id());
        assertEquals(30.0, setB.getWeight());
        assertSame(workoutB, setB.getWorkoutLog());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"workoutLogId\":20",
            "\"workoutLog\":{\"id\":20,\"user\":{\"id\":11}}",
            "\"workoutLogId\":30",
            "\"workoutLogId\":404"
    })
    void createCannotUseForeignOwnerlessOrMissingWorkout(String parent) throws Exception {
        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{" + parent + "," + FIELDS + "}"))
                .andExpect(status().isNotFound())
                .andExpect(content().json(WORKOUT_NOT_FOUND, true));
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"workoutLogId\":0", ",\"workoutLogId\":-1", ",\"workoutLog\":{\"user\":{\"id\":11}}"})
    void createRequiresAPositiveWorkoutId(String parent) throws Exception {
        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{" + FIELDS + parent + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A positive workout log ID is required"));
        verifyNoInteractions(workoutLogRepository, exerciseSetRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":null}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":{\"id\":10}}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":2,\"workoutLog\":{\"id\":20},\"workoutLogId\":20,\"id\":60,\"userId\":22}"
    })
    void updateExerciseSet_validJson_preservesWorkoutLogAndReturnsDecimalWeight(String requestBody)
            throws Exception {
        when(exerciseSetRepository.saveAndFlush(setA)).thenReturn(setA);

        mockMvc.perform(put(PATH + "/50").with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(50))
                .andExpect(jsonPath("$.weight").value(23.5))
                .andExpect(jsonPath("$.reps").value(8))
                .andExpect(jsonPath("$.setNumber").value(2))
                .andExpect(jsonPath("$.workoutLogId").value(10))
                .andExpect(jsonPath("$.workoutLog").doesNotExist());

        assertSame(workoutA, setA.getWorkoutLog());
        assertEquals(30.0, setB.getWeight());
        verify(workoutLogRepository).findOwnedForUpdate(10L, USER_A.id());
        verify(exerciseSetRepository).saveAndFlush(setA);
        verify(workoutLogRepository, never()).save(any(WorkoutLog.class));
        verify(workoutLogRepository, never()).delete(any(WorkoutLog.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"weight\":-0.5,\"reps\":8,\"setNumber\":2}",
            "{\"weight\":\"NaN\",\"reps\":8,\"setNumber\":2}",
            "{\"weight\":\"Infinity\",\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":0,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":-3,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":2.5,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":2.0,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":2147483648,\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":\"8\",\"setNumber\":2}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":0}",
            "{\"weight\":23.5,\"reps\":8,\"setNumber\":1.5}",
            "{\"reps\":8,\"setNumber\":2}",
            "{\"weight\":23.5,\"setNumber\":2}"
    })
    void invalidFieldsReturnBadRequestForCreateAndUpdate(String requestBody)
            throws Exception {
        mockMvc.perform(put(PATH + "/50").with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty());
        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workoutLogId\":10," + requestBody.substring(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertEquals(20.0, setA.getWeight());
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void updateRequiresSetNumberWhileCreateAutoAssignsNextSetNumberDeterministically() throws Exception {
        mockMvc.perform(put(PATH + "/50").with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weight\":23.5,\"reps\":8}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Set number is required"));

        when(exerciseSetRepository.saveAndFlush(any(ExerciseSet.class))).thenAnswer(call -> {
            ExerciseSet created = call.getArgument(0);
            created.setId(91L);
            return created;
        });

        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workoutLogId\":10,\"weight\":23.5,\"reps\":8}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.setNumber").value(2))
                .andExpect(jsonPath("$.weight").value(23.5))
                .andExpect(jsonPath("$.reps").value(8));
    }

    @Test
    void duplicateSetNumberOnCreateReturnsConflict() throws Exception {
        mockMvc.perform(post(PATH).with(sessionUser(USER_A)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workoutLogId\":10,\"weight\":23.5,\"reps\":8,\"setNumber\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        verify(exerciseSetRepository, never()).saveAndFlush(any(ExerciseSet.class));
    }

    @Test
    void deletingAnOwnedSetLeavesTheWorkoutAlone() throws Exception {
        mockMvc.perform(delete(PATH + "/50").with(sessionUser(USER_A)).with(csrf()))
                .andExpect(status().isNoContent());
        verify(workoutLogRepository).findOwnedForUpdate(10L, USER_A.id());
        verify(exerciseSetRepository).delete(setA);
        verify(exerciseSetRepository).flush();
        verify(workoutLogRepository, never()).save(any(WorkoutLog.class));
        verify(workoutLogRepository, never()).delete(any(WorkoutLog.class));
    }

    @Test
    void deleteIntegrityErrorReturnsAControlledConflict() throws Exception {
        doThrow(new DataIntegrityViolationException("database constraint details")).when(exerciseSetRepository).flush();

        mockMvc.perform(delete(PATH + "/50").with(sessionUser(USER_A)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Exercise set cannot be deleted while dependent records exist"));
        verify(workoutLogRepository).findOwnedForUpdate(10L, USER_A.id());
        verify(workoutLogRepository, never()).save(any(WorkoutLog.class));
        verify(workoutLogRepository, never()).delete(any(WorkoutLog.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "DELETE"})
    void rejectsAnonymousAndUnexpectedPrincipals(String method) throws Exception {
        String path = method.equals("POST") ? PATH : PATH + "/50";
        mockMvc.perform(setRequest(method, path).with(csrf())).andExpect(status().isUnauthorized());
        mockMvc.perform(setRequest(method, path).with(user("unexpected")).with(csrf()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(exerciseSetRepository, workoutLogRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "DELETE"})
    void rejectsWritesWithMissingOrInvalidCsrf(String method) throws Exception {
        String path = method.equals("POST") ? PATH : PATH + "/50";
        mockMvc.perform(setRequest(method, path).with(sessionUser(USER_A))).andExpect(status().isForbidden());
        mockMvc.perform(setRequest(method, path).with(sessionUser(USER_A)).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(exerciseSetRepository, workoutLogRepository);
    }

    private static MockHttpServletRequestBuilder setRequest(String method, String path) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path);
        if (method.equals("POST") || method.equals("PUT")) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{\"workoutLogId\":10," + FIELDS + "}");
        }
        return builder;
    }

    private Optional<ExerciseSet> ownedSet(Long id, Long userId) {
        return sets.stream().filter(set -> set.getId().equals(id))
                .filter(set -> owns(set.getWorkoutLog(), userId)).findFirst();
    }

    private static boolean owns(WorkoutLog workout, Long userId) {
        return workout != null && workout.getUser() != null && userId.equals(workout.getUser().getId());
    }

    private static User entityFor(SessionUser sessionUser) {
        return new User(sessionUser.id(), sessionUser.username(), sessionUser.email(), "test-hash");
    }
}
