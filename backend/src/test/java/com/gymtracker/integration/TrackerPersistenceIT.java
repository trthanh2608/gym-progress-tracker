package com.gymtracker.integration;

import com.gymtracker.dto.ExerciseSetCreateRequest;
import com.gymtracker.dto.ExerciseSetUpdateRequest;
import com.gymtracker.dto.WorkoutLogRequest;
import com.gymtracker.exception.ConflictException;
import com.gymtracker.model.BodyWeightLog;
import com.gymtracker.model.Exercise;
import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.NutritionLog;
import com.gymtracker.model.User;
import com.gymtracker.model.WorkoutLog;
import com.gymtracker.repository.BodyWeightLogRepository;
import com.gymtracker.repository.ExerciseRepository;
import com.gymtracker.repository.ExerciseSetRepository;
import com.gymtracker.repository.NutritionLogRepository;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.repository.WorkoutLogRepository;
import com.gymtracker.security.SessionUser;
import com.gymtracker.service.ExerciseSetService;
import com.gymtracker.service.WorkoutLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.gymtracker.security.TestSessionUsers.sessionUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// No enclosing test transaction: assertions read the outcome after the service commits or rolls back.
@SpringJUnitWebConfig(IsolatedDatabaseConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestPropertySource(properties = "spring.datasource.url=jdbc:invalid:must-not-be-used")
class TrackerPersistenceIT {

    private static final LocalDate EARLIER = LocalDate.of(2026, 11, 12);
    private static final LocalDate LATER = LocalDate.of(2026, 11, 16);

    @Autowired private WebApplicationContext webContext;
    @Autowired private EmbeddedDatabase database;
    @Autowired private UserRepository users;
    @Autowired private ExerciseRepository exercises;
    @Autowired private WorkoutLogRepository workouts;
    @Autowired private ExerciseSetRepository sets;
    @Autowired private NutritionLogRepository nutrition;
    @Autowired private BodyWeightLogRepository weights;
    @Autowired private WorkoutLogService workoutService;
    @Autowired private ExerciseSetService exerciseSetService;

    private MockMvc mvc;
    private JdbcTemplate jdbc;
    private User alice;
    private User bob;
    private Exercise exercise;

    @BeforeEach
    void seedDisposableDatabase() throws SQLException {
        // Fail closed even before creating synthetic users, if the test context is ever reconfigured.
        try (Connection connection = database.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("H2");
            assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:mem:").doesNotContain("gym_tracker");
        }
        jdbc = new JdbcTemplate(database);
        mvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
        alice = users.save(new User("alice-it", "alice@example.test", "synthetic"));
        bob = users.save(new User("bob-it", "bob@example.test", "synthetic"));
        exercise = exercises.save(new Exercise("Bench Press", "Chest"));
    }

    @Test
    void createsOwnedWorkoutAndInitialSetAndRejectsDeletingTheirParent() throws Exception {
        mvc.perform(post("/api/workout-logs").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"exerciseId":%d,"workoutDate":"%s","weight":23.5,"reps":8,"userId":%d}
                                """.formatted(exercise.getId(), LATER, bob.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exerciseSetId").isNumber())
                .andExpect(jsonPath("$.weight").value(23.5));

        WorkoutLog workout = workouts.findByUser_Id(alice.getId()).get(0);
        assertThat(workouts.count()).isEqualTo(1);
        assertThat(workout.getWorkoutDate()).isEqualTo(LATER);
        assertThat(workout.getUser().getId()).isEqualTo(alice.getId());
        assertThat(workout.getExercise().getId()).isEqualTo(exercise.getId());
        assertThat(sets.findAll()).singleElement().satisfies(set -> {
            assertThat(set.getWorkoutLog().getId()).isEqualTo(workout.getId());
            assertThat(set.getSetNumber()).isEqualTo(1);
            assertThat(set.getWeight()).isEqualTo(23.5);
            assertThat(set.getReps()).isEqualTo(8);
        });

        mvc.perform(delete("/api/workout-logs/{id}", workout.getId())
                        .with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(workouts.existsById(workout.getId())).isTrue();
        assertThat(sets.existsByWorkoutLog_Id(workout.getId())).isTrue();
    }

    @Test
    void childInsertRejectedByDatabaseRollsBackWorkoutAndPreservesExistingRows() {
        ExerciseSet existing = saveSet(alice, EARLIER, 20.0);
        // Fault injection only in this test's disposable schema. The value passes application validation.
        jdbc.execute("alter table exercise_sets add constraint reject_it_weight check (weight <> 234.5)");
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal(alice), null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
        SecurityContextHolder.setContext(context);
        try {
            var failure = assertThrows(DataIntegrityViolationException.class, () -> workoutService.submitWorkout(
                    new WorkoutLogRequest(exercise.getId(), LATER, 234.5, 8)));
            var cause = assertInstanceOf(SQLException.class, NestedExceptionUtils.getMostSpecificCause(failure));
            assertThat(cause.getSQLState()).isEqualTo("23513");
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(workouts.findAll()).extracting(WorkoutLog::getId).containsExactly(existing.getWorkoutLog().getId());
        assertThat(sets.findAll()).extracting(ExerciseSet::getId).containsExactly(existing.getId());
    }

    @Test
    void onlyOwnersCanReadWorkoutsAndWriteSets() throws Exception {
        ExerciseSet aliceSet = saveSet(alice, EARLIER, 23.5);
        ExerciseSet bobSet = saveSet(bob, LATER, 31.25);
        workouts.save(new WorkoutLog(null, exercise, LATER));

        mvc.perform(get("/api/workout-logs").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(aliceSet.getWorkoutLog().getId()));
        mvc.perform(get("/api/workout-logs").with(sessionUser(principal(bob))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bobSet.getWorkoutLog().getId()));

        mvc.perform(put("/api/exercise-sets/{id}", bobSet.getId()).with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"weight":99.5,"reps":5,"setNumber":2}
                                """))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/exercise-sets/{id}", bobSet.getId()).with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/exercise-sets").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workoutLogId":%d,"weight":99.5,"reps":5,"setNumber":2}
                                """.formatted(bobSet.getWorkoutLog().getId())))
                .andExpect(status().isNotFound());

        assertThat(sets.count()).isEqualTo(2);
        ExerciseSet unchanged = sets.findById(bobSet.getId()).orElseThrow();
        assertThat(unchanged.getWeight()).isEqualTo(31.25);
        assertThat(unchanged.getReps()).isEqualTo(bobSet.getReps());
        assertThat(unchanged.getSetNumber()).isEqualTo(bobSet.getSetNumber());
        assertThat(unchanged.getWorkoutLog().getId()).isEqualTo(bobSet.getWorkoutLog().getId());
        assertThat(sets.findOwnedWorkoutLogId(bobSet.getId(), bob.getId()))
                .contains(bobSet.getWorkoutLog().getId());
    }

    @Test
    void nutritionAndBodyWeightQueriesPreserveDecimalsDatesAndOwnerScoping() throws Exception {
        nutrition.save(new NutritionLog(alice, LATER, 2100.25, 135.5, 240.125, 70.75));
        nutrition.save(new NutritionLog(alice, EARLIER, 2000.5, 120.5, 220.25, 65.75));
        nutrition.save(new NutritionLog(bob, LATER, 2700.25, 156.5, 300.25, 80.25));
        nutrition.save(new NutritionLog(null, LATER, 999.0, 99.0, 99.0, 99.0));
        weights.save(new BodyWeightLog(alice, LATER, 60.25));
        weights.save(new BodyWeightLog(alice, EARLIER, 59.5));
        weights.save(new BodyWeightLog(bob, LATER, 80.125));
        weights.save(new BodyWeightLog(null, LATER, 99.0));

        mvc.perform(get("/api/nutrition-logs").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].logDate").value(LATER.toString()))
                .andExpect(jsonPath("$[0].calories").value(2100.25))
                .andExpect(jsonPath("$[0].protein").value(135.5))
                .andExpect(jsonPath("$[0].carbs").value(240.125))
                .andExpect(jsonPath("$[0].fat").value(70.75))
                .andExpect(jsonPath("$[1].logDate").value(EARLIER.toString()));
        mvc.perform(get("/api/nutrition-logs").with(sessionUser(principal(bob))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].calories").value(2700.25));

        mvc.perform(get("/api/body-weight-logs").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].logDate").value(LATER.toString()))
                .andExpect(jsonPath("$[0].weight").value(60.25))
                .andExpect(jsonPath("$[1].logDate").value(EARLIER.toString()))
                .andExpect(jsonPath("$[1].weight").value(59.5));
        mvc.perform(get("/api/body-weight-logs").with(sessionUser(principal(bob))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].weight").value(80.125));
    }

    @Test
    void exerciseProgressIsChronologicalAndExcludesForeignAndUnassignedSets() throws Exception {
        saveSet(alice, LATER, 26.25);
        saveSet(bob, LATER, 52.5);
        saveSet(alice, EARLIER, 23.5);
        saveSet(null, LATER, 99.0);
        sets.save(new ExerciseSet(null, 1, 99.0, 8));

        mvc.perform(get("/api/exercises/{id}/progress", exercise.getId()).with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].date").value(EARLIER.toString()))
                .andExpect(jsonPath("$[0].weight").value(23.5))
                .andExpect(jsonPath("$[0].reps").value(8))
                .andExpect(jsonPath("$[1].date").value(LATER.toString()))
                .andExpect(jsonPath("$[1].weight").value(26.25));
        mvc.perform(get("/api/exercises/{id}/progress", exercise.getId()).with(sessionUser(principal(bob))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].weight").value(52.5));
        mvc.perform(get("/api/exercise-sets").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void generatedSchemaHasPrimaryKeysAndForeignKeysThatRejectADanglingParent(TestReporter audit) throws SQLException {
        Map<String, Set<String>> parents = Map.of(
                "USERS", Set.of(),
                "EXERCISES", Set.of(),
                "WORKOUT_LOGS", Set.of("USERS", "EXERCISES"),
                "EXERCISE_SETS", Set.of("WORKOUT_LOGS"),
                "NUTRITION_LOGS", Set.of("USERS"),
                "BODY_WEIGHT_LOGS", Set.of("USERS"));
        try (Connection connection = database.getConnection()) {
            var metadata = connection.getMetaData();
            for (var table : parents.entrySet()) {
                try (ResultSet keys = metadata.getPrimaryKeys(null, connection.getSchema(), table.getKey())) {
                    assertThat(columns(keys, "COLUMN_NAME")).as("%s primary key", table.getKey()).containsExactly("ID");
                }
                try (ResultSet keys = metadata.getImportedKeys(null, connection.getSchema(), table.getKey())) {
                    assertThat(columns(keys, "PKTABLE_NAME")).as("%s foreign keys", table.getKey())
                            .isEqualTo(table.getValue());
                }
            }
            try (ResultSet indexes = metadata.getIndexInfo(null, connection.getSchema(), "USERS", true, false)) {
                // Report the current schema without making future uniqueness improvements fail this test.
                audit.publishEntry("Disposable H2 users unique index columns", columns(indexes, "COLUMN_NAME").toString());
            }
        }

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into exercise_sets (workout_log_id, set_number, weight, reps) values (?, ?, ?, ?)",
                Long.MAX_VALUE, 1, 23.5, 8));
        assertThat(sets.count()).isZero();
    }

    @Test
    void multiSetWorkoutLifecyclePreservesEmptyWorkoutsRejectsFractionsAndEnforcesOwnership() throws Exception {
        // 1. Reject fractional reps on create
        mvc.perform(post("/api/workout-logs").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"exerciseId":%d,"workoutDate":"%s","weight":23.5,"reps":2.5}
                                """.formatted(exercise.getId(), LATER)))
                .andExpect(status().isBadRequest());
        assertThat(workouts.count()).isZero();

        // 2. Create workout with valid set
        String createdJson = mvc.perform(post("/api/workout-logs").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"exerciseId":%d,"workoutDate":"%s","weight":23.5,"reps":8}
                                """.formatted(exercise.getId(), LATER)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long workoutId = workouts.findByUser_Id(alice.getId()).get(0).getId();
        assertThat(createdJson).contains("\"weight\":23.5");

        // 3. Reject fractional reps on add set, then add valid 2nd set (auto setNumber = 2)
        mvc.perform(post("/api/exercise-sets").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workoutLogId":%d,"weight":25.5,"reps":2.5}
                                """.formatted(workoutId)))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/exercise-sets").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workoutLogId":%d,"weight":25.5,"reps":6}
                                """.formatted(workoutId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.setNumber").value(2))
                .andExpect(jsonPath("$.weight").value(25.5))
                .andExpect(jsonPath("$.reps").value(6));

        var aliceSets = sets.findByWorkoutLog_User_Id(alice.getId());
        assertThat(aliceSets).hasSize(2);
        Long firstSetId = aliceSets.get(0).getId();
        Long secondSetId = aliceSets.get(1).getId();

        // 4. Reject fractional reps on update, then update valid decimal weight & integer reps
        mvc.perform(put("/api/exercise-sets/{id}", firstSetId).with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"setNumber":1,"weight":24.5,"reps":2.5}
                                """))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/exercise-sets/{id}", firstSetId).with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"setNumber":1,"weight":24.5,"reps":10}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weight").value(24.5))
                .andExpect(jsonPath("$.reps").value(10));

        // 5. Foreign user B cannot add a set to A's workout
        mvc.perform(post("/api/exercise-sets").with(sessionUser(principal(bob))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workoutLogId":%d,"weight":50.0,"reps":5}
                                """.formatted(workoutId)))
                .andExpect(status().isNotFound());

        // 6. Delete both sets -> parent WorkoutLog remains in /api/workout-logs AND /api/workout-logs/history
        mvc.perform(delete("/api/exercise-sets/{id}", firstSetId).with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/exercise-sets/{id}", secondSetId).with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(sets.findByWorkoutLog_User_Id(alice.getId())).isEmpty();
        assertThat(workouts.findByUser_Id(alice.getId())).hasSize(1);
        mvc.perform(get("/api/workout-logs").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(workoutId));
        mvc.perform(get("/api/workout-logs/history").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(workoutId))
                .andExpect(jsonPath("$[0].sets.length()").value(0));

        // 7. Add a new set to the empty workout (auto setNumber = 1)
        mvc.perform(post("/api/exercise-sets").with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workoutLogId":%d,"weight":27.5,"reps":12}
                                """.formatted(workoutId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.setNumber").value(1))
                .andExpect(jsonPath("$.weight").value(27.5))
                .andExpect(jsonPath("$.reps").value(12));
        mvc.perform(get("/api/workout-logs/history").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sets.length()").value(1))
                .andExpect(jsonPath("$[0].sets[0].weight").value(27.5))
                .andExpect(jsonPath("$[0].sets[0].reps").value(12));
    }

    @Test
    void emptyOwnedWorkoutCanBeDeletedWhilePreservingUnrelatedRecordsAndEnforcingOwnership() throws Exception {
        WorkoutLog aliceEmpty = workouts.save(new WorkoutLog(alice, exercise, EARLIER));
        ExerciseSet aliceNonemptySet = saveSet(alice, LATER, 40.5);
        ExerciseSet bobSet = saveSet(bob, LATER, 60.5);

        // Nonempty workout cannot be deleted (409)
        mvc.perform(delete("/api/workout-logs/{id}", aliceNonemptySet.getWorkoutLog().getId())
                        .with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isConflict());

        // Bob cannot delete Alice's empty workout (404)
        mvc.perform(delete("/api/workout-logs/{id}", aliceEmpty.getId())
                        .with(sessionUser(principal(bob))).with(csrf()))
                .andExpect(status().isNotFound());

        // Missing CSRF is rejected (403)
        mvc.perform(delete("/api/workout-logs/{id}", aliceEmpty.getId())
                        .with(sessionUser(principal(alice))))
                .andExpect(status().isForbidden());
        assertThat(workouts.existsById(aliceEmpty.getId())).isTrue();

        // Owner deletes empty workout with CSRF -> 204, leaving unrelated workouts/sets intact
        mvc.perform(delete("/api/workout-logs/{id}", aliceEmpty.getId())
                        .with(sessionUser(principal(alice))).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(workouts.existsById(aliceEmpty.getId())).isFalse();
        assertThat(workouts.existsById(aliceNonemptySet.getWorkoutLog().getId())).isTrue();
        assertThat(sets.existsById(aliceNonemptySet.getId())).isTrue();
        assertThat(workouts.existsById(bobSet.getWorkoutLog().getId())).isTrue();
        assertThat(sets.existsById(bobSet.getId())).isTrue();
        mvc.perform(get("/api/workout-logs").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(aliceNonemptySet.getWorkoutLog().getId()));
        mvc.perform(get("/api/workout-logs/history").with(sessionUser(principal(alice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(aliceNonemptySet.getWorkoutLog().getId()));
    }

    @Test
    void updatesSetNumberAndRejectsDuplicateSetNumberInDatabase() throws Exception {
        WorkoutLog workout = workouts.save(new WorkoutLog(alice, exercise, LATER));
        ExerciseSet set1 = sets.save(new ExerciseSet(workout, 1, 50.0, 8));
        ExerciseSet set2 = sets.save(new ExerciseSet(workout, 2, 55.0, 8));

        mvc.perform(put("/api/exercise-sets/{id}", set1.getId())
                        .with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"setNumber\":3,\"weight\":52.5,\"reps\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setNumber").value(3))
                .andExpect(jsonPath("$.weight").value(52.5))
                .andExpect(jsonPath("$.reps").value(10));

        assertThat(sets.findById(set1.getId())).get().satisfies(saved -> {
            assertThat(saved.getSetNumber()).isEqualTo(3);
            assertThat(saved.getWeight()).isEqualTo(52.5);
            assertThat(saved.getReps()).isEqualTo(10);
        });

        mvc.perform(put("/api/exercise-sets/{id}", set2.getId())
                        .with(sessionUser(principal(alice))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"setNumber\":3,\"weight\":57.5,\"reps\":6}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Set number already exists for this workout"));

        assertThat(sets.findById(set2.getId())).get().satisfies(saved -> {
            assertThat(saved.getSetNumber()).isEqualTo(2);
            assertThat(saved.getWeight()).isEqualTo(55.0);
        });
    }

    @Test
    void concurrentSiblingSetUpdatesTargetingSameSetNumberSerializeWithSingleConflict() throws Exception {
        WorkoutLog workout = workouts.save(new WorkoutLog(alice, exercise, LATER));
        ExerciseSet set1 = sets.save(new ExerciseSet(workout, 1, 50.0, 8));
        ExerciseSet set2 = sets.save(new ExerciseSet(workout, 2, 55.0, 8));

        List<Throwable> failures = runSetNumberRace(
                () -> exerciseSetService.updateExerciseSet(set1.getId(), new ExerciseSetUpdateRequest(3, 52.5, 8)),
                () -> exerciseSetService.updateExerciseSet(set2.getId(), new ExerciseSetUpdateRequest(3, 57.5, 8)));

        assertThat(failures).singleElement().isInstanceOf(ConflictException.class);
        List<Integer> persistedSetNumbers = sets.findByWorkoutLog_User_Id(alice.getId()).stream()
                .map(ExerciseSet::getSetNumber)
                .toList();
        assertThat(persistedSetNumbers).hasSize(2).doesNotHaveDuplicates().contains(3);
    }

    @Test
    void concurrentCreateAndUpdateTargetingSameSetNumberSerializeWithSingleConflict() throws Exception {
        WorkoutLog workout = workouts.save(new WorkoutLog(alice, exercise, LATER));
        ExerciseSet set1 = sets.save(new ExerciseSet(workout, 1, 50.0, 8));

        List<Throwable> failures = runSetNumberRace(
                () -> exerciseSetService.createExerciseSet(
                        new ExerciseSetCreateRequest(workout.getId(), null, 3, 60.0, 6)),
                () -> exerciseSetService.updateExerciseSet(
                        set1.getId(), new ExerciseSetUpdateRequest(3, 52.5, 8)));

        assertThat(failures).singleElement().isInstanceOf(ConflictException.class);
        List<Integer> persistedSetNumbers = sets.findByWorkoutLog_User_Id(alice.getId()).stream()
                .map(ExerciseSet::getSetNumber)
                .toList();
        assertThat(persistedSetNumbers).doesNotHaveDuplicates().contains(3);
        assertThat(persistedSetNumbers.size()).isBetween(1, 2);
        assertThat(Set.copyOf(persistedSetNumbers)).isIn(Set.of(3), Set.of(1, 3));
    }

    private List<Throwable> runSetNumberRace(Callable<ExerciseSet> first, Callable<ExerciseSet> second)
            throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        SessionUser owner = principal(alice);
        try {
            List<Future<Throwable>> futures = new ArrayList<>();
            for (Callable<ExerciseSet> operation : List.of(first, second)) {
                futures.add(executor.submit(() -> {
                    SecurityContextHolder.getContext().setAuthentication(
                            UsernamePasswordAuthenticationToken.authenticated(
                                    owner, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
                    try {
                        ready.countDown();
                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timed out waiting to start concurrent test");
                        }
                        operation.call();
                        return null;
                    } catch (Throwable thrown) {
                        return thrown;
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                try {
                    Throwable outcome = future.get(10, TimeUnit.SECONDS);
                    if (outcome != null) {
                        failures.add(outcome);
                    }
                } catch (ExecutionException ex) {
                    failures.add(ex.getCause());
                }
            }
            return failures;
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private ExerciseSet saveSet(User owner, LocalDate date, double weight) {
        WorkoutLog workout = workouts.save(new WorkoutLog(owner, exercise, date));
        return sets.save(new ExerciseSet(workout, 1, weight, 8));
    }

    private static SessionUser principal(User user) {
        return new SessionUser(user.getId(), user.getUsername(), user.getEmail());
    }

    private static Set<String> columns(ResultSet rows, String columnName) throws SQLException {
        Set<String> values = new HashSet<>();
        while (rows.next()) {
            String value = rows.getString(columnName);
            if (value != null) values.add(value);
        }
        return values;
    }
}
