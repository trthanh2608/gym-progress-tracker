package com.gymtracker.controller;

import com.gymtracker.config.SecurityConfig;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.ExerciseService;
import com.gymtracker.service.ExerciseSetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExerciseController.class)
@Import({ExerciseSetService.class, SecurityConfig.class})
class ExerciseProgressControllerTest {

    private static final String EXERCISES = "/api/exercises";
    private static final String PROGRESS = EXERCISES + "/{id}/progress";
    private static final Exercise BENCH_PRESS = new Exercise(1L, "Bench Press", "Chest");
    private static final Exercise SQUAT = new Exercise(2L, "Squat", "Legs");
    private static final SessionUser USER_A = new SessionUser(11L, "alice", "alice@example.test");
    private static final SessionUser USER_B = new SessionUser(22L, "bob", "bob@example.test");
    private static final SessionUser NEW_USER = new SessionUser(33L, "new", "new@example.test");
    private static final LocalDate EARLIER = LocalDate.of(2026, 11, 12);
    private static final LocalDate LATER = LocalDate.of(2026, 11, 16);

    @Autowired private MockMvc mvc;
    @MockitoBean private ExerciseSetRepository sets;
    @MockitoBean private WorkoutLogRepository workouts;
    @MockitoBean private ExerciseService exercises;
    @MockitoBean private LoginAuthenticationProvider loginAuthenticationProvider;

    @BeforeEach
    void stubProgressQueryAcrossUsersAndExercises() {
        User alice = account(USER_A);
        User bob = account(USER_B);
        List<ExerciseSet> records = List.of(
                set(alice, BENCH_PRESS, LATER, 25.0, 9),
                set(bob, BENCH_PRESS, LATER, 55.0, 6),
                set(null, BENCH_PRESS, LATER, 100.0, 5),
                new ExerciseSet(null, 1, 200.0, 4),
                set(alice, SQUAT, EARLIER, 40.0, 10),
                set(alice, BENCH_PRESS, EARLIER, 23.5, 8));

        when(sets.findProgressByExerciseIdAndUserId(
                anyLong(), anyLong(), any(), any(), any())).thenAnswer(call -> {
            Long exerciseId = call.getArgument(0);
            Long userId = call.getArgument(1);
            return records.stream()
                    .filter(set -> matchesProgressQuery(set.getWorkoutLog(), exerciseId, userId))
                    .sorted(Comparator.comparing(set -> set.getWorkoutLog().getWorkoutDate()))
                    .map(set -> new com.gymtracker.dto.ExerciseProgressDto(
                            set.getWorkoutLog().getWorkoutDate(), set.getWeight(), set.getReps()))
                    .toList();
        });
    }

    @Test
    void accountsSeeOnlyTheirOwnPointsInDateOrderWithTheExistingResponseFields() throws Exception {
        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()).with(sessionUser(USER_A)))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [
                          {"date":"2026-11-12","weight":23.5,"reps":8},
                          {"date":"2026-11-16","weight":25.0,"reps":9}
                        ]
                        """, true));

        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()).with(sessionUser(USER_B)))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"date":"2026-11-16","weight":55.0,"reps":6}]
                        """, true));

        verify(sets).findProgressByExerciseIdAndUserId(
                eq(BENCH_PRESS.getId()), eq(USER_A.id()), isNull(), isNull(), any());
        verify(sets).findProgressByExerciseIdAndUserId(
                eq(BENCH_PRESS.getId()), eq(USER_B.id()), isNull(), isNull(), any());
    }

    @Test
    void requestIdentityFieldsCannotOverrideTheSessionUser() throws Exception {
        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()).with(sessionUser(USER_A))
                        .queryParam("userId", USER_B.id().toString())
                        .header("X-User-Id", USER_B.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + USER_B.id() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].weight").value(23.5))
                .andExpect(jsonPath("$[1].weight").value(25.0));

        verify(sets).findProgressByExerciseIdAndUserId(
                eq(BENCH_PRESS.getId()), eq(USER_A.id()), isNull(), isNull(), any());
        verifyNoMoreInteractions(sets);
    }

    @Test
    void exerciseFilterWorksForAccountsWithAndWithoutProgress() throws Exception {
        mvc.perform(get(PROGRESS, SQUAT.getId()).with(sessionUser(USER_A)))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"date":"2026-11-12","weight":40.0,"reps":10}]
                        """, true));
        mvc.perform(get(PROGRESS, SQUAT.getId()).with(sessionUser(USER_B)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", true));
    }

    @Test
    void newAccountsAndUnknownExerciseIdsReturnEmptyArrays() throws Exception {
        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()).with(sessionUser(NEW_USER)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", true));
        mvc.perform(get(PROGRESS, 999L).with(sessionUser(USER_A)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", true));
        verifyNoInteractions(exercises);
    }

    @Test
    void progressRejectsAnonymousAndUnexpectedPrincipals() throws Exception {
        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(PROGRESS, BENCH_PRESS.getId()).with(user("unexpected")))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(sets, workouts);
    }

    @Test
    void catalogCollectionAndByIdArePublic() throws Exception {
        when(exercises.getAllExercises()).thenReturn(List.of(BENCH_PRESS, SQUAT));
        when(exercises.getExerciseById(BENCH_PRESS.getId())).thenReturn(Optional.of(BENCH_PRESS));

        mvc.perform(get(EXERCISES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(EXERCISES + "/{id}", BENCH_PRESS.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Bench Press"));
        when(exercises.getExerciseById(999L)).thenReturn(Optional.empty());
        mvc.perform(get(EXERCISES + "/{id}", 999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Exercise not found"));
        verifyNoInteractions(sets, workouts);
    }

    private static boolean matchesProgressQuery(WorkoutLog workout, Long exerciseId, Long userId) {
        return workout != null && workout.getExercise() != null && workout.getUser() != null
                && exerciseId.equals(workout.getExercise().getId()) && userId.equals(workout.getUser().getId());
    }

    private static User account(SessionUser principal) {
        return new User(principal.id(), principal.username(), principal.email(), "synthetic-hash");
    }

    private static ExerciseSet set(User owner, Exercise exercise, LocalDate date, double weight, int reps) {
        return new ExerciseSet(new WorkoutLog(owner, exercise, date), 1, weight, reps);
    }
}
