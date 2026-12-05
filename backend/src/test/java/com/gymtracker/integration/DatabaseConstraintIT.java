package com.gymtracker.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.controller.AuthController;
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
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig({IsolatedDatabaseConfig.class, DatabaseConstraintIT.RegistrationTestConfig.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class DatabaseConstraintIT {

    private static final String FIXTURE_PASSWORD = "Synthetic-test-only8!";
    private static final LocalDate DAY = LocalDate.of(2026, 11, 16);

    @Autowired private EmbeddedDatabase database;
    @Autowired private WebApplicationContext webContext;
    @Autowired private UserRepository users;
    @Autowired private ExerciseRepository exercises;
    @Autowired private WorkoutLogRepository workouts;
    @Autowired private ExerciseSetRepository sets;
    @Autowired private BodyWeightLogRepository weights;
    @Autowired private NutritionLogRepository nutrition;
    @Autowired private RegistrationGate encoder;

    private final ObjectMapper json = new ObjectMapper();
    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void useDisposableDatabase() throws SQLException {
        try (var connection = database.getConnection()) {
            var metadata = connection.getMetaData();
            assertThat(metadata.getDatabaseProductName()).isEqualTo("H2");
            assertThat(metadata.getURL()).startsWith("jdbc:h2:mem:").doesNotContain("gym_tracker");
        }
        jdbc = new JdbcTemplate(database);
        mvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
    }

    @Nested
    class CurrentBehavior {

        @Test
        void committedDuplicatesReturnConflictForBothExactAndMixedCaseRequests() throws Exception {
            register(new Account("  Lifter  ", "  LIFTER@EXAMPLE.TEST  "))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.username").value("Lifter"))
                    .andExpect(jsonPath("$.email").value("lifter@example.test"))
                    .andExpect(jsonPath("$.password").doesNotExist());

            for (String username : List.of("Lifter", "lIFTER")) {
                register(new Account(username, "other@example.test"))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.message").value("Username is already in use"))
                        .andExpect(jsonPath("$.password").doesNotExist());
            }
            for (String email : List.of("lifter@example.test", "LIFTER@EXAMPLE.TEST")) {
                register(new Account("Other", email))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.message").value("Email is already in use"))
                        .andExpect(jsonPath("$.password").doesNotExist());
            }
            assertThat(users.count()).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from users where username = ?", Long.class, "lifter"))
                    .isZero();
            mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsBytes(Map.of("username", "  LIFTER  ", "password", FIXTURE_PASSWORD))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.username").value("Lifter"))
                    .andExpect(jsonPath("$.password").doesNotExist());
        }

        @ParameterizedTest
        @EnumSource(Identity.class)
        void concurrentRegistrationCanCommitTwoAccountsAfterBothLookupsPass(Identity identity) throws Exception {
            var pair = collidingAccounts(identity);
            // The real service hashes the password after its checks and before saving.
            encoder.alignBeforeSave();
            var responses = concurrently(
                    () -> register(pair.get(0)).andReturn().getResponse().getStatus(),
                    () -> register(pair.get(1)).andReturn().getResponse().getStatus());

            assertThat(responses).containsExactly(201, 201);
            assertThat(users.count()).isEqualTo(2);
            if (identity == Identity.USERNAME) {
                assertThat(users.findAll()).extracting(User::getUsername).containsExactlyInAnyOrder("Lifter", "LIFTER");
                assertThrows(IncorrectResultSizeDataAccessException.class,
                        () -> users.findByUsernameIgnoreCase("lifter"));
            } else {
                assertThat(users.findAll()).extracting(User::getEmail).containsOnly("alice@example.test");
            }
        }

        @Test
        void generatedForeignKeysRejectDanglingIdsButPermitNullAssignments() {
            for (Reference reference : savedReferences()) {
                assertDatabaseViolation("23506", () -> setReference(reference, Long.MAX_VALUE));
                assertThat(setReference(reference, null)).isEqualTo(1);
                String query = "select count(*) from %s where id = ? and %s is null"
                        .formatted(reference.table(), reference.column());
                assertThat(jdbc.queryForObject(query, Long.class, reference.rowId())).isEqualTo(1);
            }
        }
    }

    @Nested
    class ProposedConstraints {

        @BeforeEach
        void createTestOnlyIdentityTable() {
            jdbc.execute("""
                    create table proposed_account_keys (
                        id bigint generated by default as identity primary key,
                        username_key varbinary(2048) not null,
                        email_key varbinary(2048) not null,
                        constraint uq_users_username_key unique (username_key),
                        constraint uq_users_email_key unique (email_key)
                    )
                    """);
        }

        @Test
        void canonicalKeysRejectCaseVariantsAndMissingKeysAndKeepAccentsDistinct() {
            insertProposedAccount(new Account(" Lifter ", " Alice@Example.Test "));
            assertDatabaseViolation("23505", () -> insertProposedAccount(new Account("lifter", "other@example.test")));
            assertDatabaseViolation("23505", () -> insertProposedAccount(new Account("Other", "alice@example.test")));
            assertDatabaseViolation("23502", () -> jdbc.update(
                    "insert into proposed_account_keys (username_key, email_key) values (?, ?)",
                    null, canonicalKey("missing-key@example.test")));
            insertProposedAccount(new Account("L\u00edfter", "distinct@example.test"));
            assertThat(proposedCount()).isEqualTo(2);
        }

        @ParameterizedTest
        @EnumSource(Identity.class)
        void uniqueKeysAllowOnlyOneConcurrentInsertForEachIdentity(Identity identity) throws Exception {
            var pair = collidingAccounts(identity);
            var start = new CyclicBarrier(2);
            var violations = concurrently(
                    () -> insertAfterBarrier(pair.get(0), start),
                    () -> insertAfterBarrier(pair.get(1), start));

            assertThat(violations).containsExactlyInAnyOrder("committed", "23505");
            assertThat(proposedCount()).isEqualTo(1);
        }

        @Test
        void requiredRelationshipsRejectNullAndStillRejectDanglingIds() {
            for (Reference reference : savedReferences()) {
                // This DDL changes only this test's fresh in-memory schema.
                jdbc.execute("alter table %s alter column %s set not null".formatted(reference.table(), reference.column()));
                assertDatabaseViolation("23502", () -> setReference(reference, null));
                assertDatabaseViolation("23506", () -> setReference(reference, Long.MAX_VALUE));
                String query = "select %s from %s where id = ?".formatted(reference.column(), reference.table());
                assertThat(jdbc.queryForObject(query, Long.class, reference.rowId())).isEqualTo(reference.parentId());
            }
        }
    }

    private ResultActions register(Account account) throws Exception {
        return mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", account.username(),
                        "email", account.email(), "password", FIXTURE_PASSWORD))));
    }

    private List<Reference> savedReferences() {
        var owner = users.save(new User("legacy-fixture", "legacy@example.test", "synthetic"));
        var exercise = exercises.save(new Exercise("Row", null));
        var workout = workouts.save(new WorkoutLog(owner, exercise, DAY));
        var set = sets.save(new ExerciseSet(workout, 1, 23.5, 8));
        var weight = weights.save(new BodyWeightLog(owner, DAY, 60.25));
        var meal = nutrition.save(new NutritionLog(owner, DAY, 2200.0, 130.0, 220.0, 70.0));
        return List.of(
                new Reference("workout_logs", "user_id", workout.getId(), owner.getId()),
                new Reference("workout_logs", "exercise_id", workout.getId(), exercise.getId()),
                new Reference("exercise_sets", "workout_log_id", set.getId(), workout.getId()),
                new Reference("body_weight_logs", "user_id", weight.getId(), owner.getId()),
                new Reference("nutrition_logs", "user_id", meal.getId(), owner.getId()));
    }

    private int setReference(Reference reference, Long parentId) {
        String update = "update %s set %s = ? where id = ?".formatted(reference.table(), reference.column());
        return jdbc.update(update, parentId, reference.rowId());
    }

    private void insertProposedAccount(Account account) {
        jdbc.update("insert into proposed_account_keys (username_key, email_key) values (?, ?)",
                canonicalKey(account.username()), canonicalKey(account.email()));
    }

    private String insertAfterBarrier(Account account, CyclicBarrier start) {
        await(start);
        try {
            insertProposedAccount(account);
            return "committed";
        } catch (DuplicateKeyException failure) {
            return sqlState(failure);
        }
    }

    private long proposedCount() {
        return jdbc.queryForObject("select count(*) from proposed_account_keys", Long.class);
    }

    private static byte[] canonicalKey(String value) {
        return value.strip().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
    }

    private static List<Account> collidingAccounts(Identity identity) {
        return List.of(new Account("Lifter", "alice@example.test"),
                identity == Identity.USERNAME
                        ? new Account("LIFTER", "other@example.test")
                        : new Account("Other", "ALICE@EXAMPLE.TEST"));
    }

    private static void assertDatabaseViolation(String expectedState, Runnable insert) {
        var failure = assertThrows(DataIntegrityViolationException.class, insert::run);
        assertThat(sqlState(failure)).isEqualTo(expectedState);
    }

    private static String sqlState(DataIntegrityViolationException failure) {
        return assertInstanceOf(SQLException.class, NestedExceptionUtils.getMostSpecificCause(failure)).getSQLState();
    }

    private static <T> List<T> concurrently(Callable<T> first, Callable<T> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            var left = executor.submit(first);
            var right = executor.submit(second);
            return List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Test synchronization interrupted", exception);
        } catch (java.util.concurrent.BrokenBarrierException | java.util.concurrent.TimeoutException exception) {
            throw new IllegalStateException("Both synthetic requests did not reach the test barrier", exception);
        }
    }

    private enum Identity { USERNAME, EMAIL }

    private record Account(String username, String email) { }

    private record Reference(String table, String column, Long rowId, Long parentId) { }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AuthController.class, RegistrationService.class})
    static class RegistrationTestConfig {

        @Bean
        @Primary
        LocalValidatorFactoryBean registrationValidator() {
            return new LocalValidatorFactoryBean();
        }

        @Bean
        @Primary
        RegistrationGate registrationGate(@Qualifier("passwordEncoder") PasswordEncoder delegate) {
            return new RegistrationGate(delegate);
        }
    }

    private static final class RegistrationGate implements PasswordEncoder {
        private final PasswordEncoder delegate;
        private volatile CyclicBarrier beforeSave;

        private RegistrationGate(PasswordEncoder delegate) {
            this.delegate = delegate;
        }

        void alignBeforeSave() {
            beforeSave = new CyclicBarrier(2);
        }

        @Override
        public String encode(CharSequence rawPassword) {
            CyclicBarrier barrier = beforeSave;
            if (barrier != null) await(barrier);
            return delegate.encode(rawPassword);
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            return delegate.matches(rawPassword, encodedPassword);
        }
    }
}
